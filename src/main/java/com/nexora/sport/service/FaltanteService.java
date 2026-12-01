package com.nexora.sport.service;

import com.nexora.sport.dto.FaltanteDto;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.dto.PagoFaltanteDto;
import com.nexora.sport.dto.PagoFaltanteRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.FaltanteRepository;
import com.nexora.sport.repository.MovimientoEfectivoRepository;
import com.nexora.sport.repository.PagoFaltanteRepository;
import com.nexora.sport.repository.UsuarioRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Faltantes (homologado con DemoPV#ShortageService): dinero que una persona debe cubrir porque
 * falto en una entrega o en un arqueo. Se crean al resolver la diferencia como faltante
 * confirmado (CorteCajaService) y se saldan con pagos/abonos: el efectivo puede entrar a la
 * caja de un corte abierto (queda una entrada PAGO_FALTANTE en ese corte) o cubrirse por fuera.
 * Solo administradores, con el mismo alcance por sucursal que los cortes.
 */
@Service
public class FaltanteService {

    private static final NumberFormat MONEDA = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));

    private final FaltanteRepository faltanteRepository;
    private final PagoFaltanteRepository pagoRepository;
    private final MovimientoEfectivoRepository movimientoRepository;
    private final UsuarioRepository usuarioRepository;
    private final MovimientoEfectivoService movimientoService;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;

    public FaltanteService(FaltanteRepository faltanteRepository, PagoFaltanteRepository pagoRepository,
                           MovimientoEfectivoRepository movimientoRepository, UsuarioRepository usuarioRepository,
                           MovimientoEfectivoService movimientoService, TenantScope tenantScope, BloqueoFilas bloqueoFilas) {
        this.faltanteRepository = faltanteRepository;
        this.pagoRepository = pagoRepository;
        this.movimientoRepository = movimientoRepository;
        this.usuarioRepository = usuarioRepository;
        this.movimientoService = movimientoService;
        this.tenantScope = tenantScope;
        this.bloqueoFilas = bloqueoFilas;
    }

    /** Abiertos (pendientes o con abonos) o pagados. */
    @Transactional(readOnly = true)
    public PageResponse<FaltanteDto> listar(boolean pagados, Pageable pageable, Usuario actor) {
        requerirAdmin(actor);
        List<EstadoFaltante> estados = pagados ? List.of(EstadoFaltante.PAGADO)
                : List.of(EstadoFaltante.PENDIENTE, EstadoFaltante.PARCIAL);
        return PageResponse.of(faltanteRepository.buscar(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor),
                estados, pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public BigDecimal totalPendiente(Usuario actor) {
        requerirAdmin(actor);
        return faltanteRepository.totalPendiente(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor));
    }

    @Transactional(readOnly = true)
    public List<PagoFaltanteDto> pagos(Long id, Usuario actor) {
        requerirAdmin(actor);
        buscarEnAlcance(id, actor);
        return pagoRepository.findByFaltanteIdOrderByCreatedAtAsc(id).stream().map(this::toDto).toList();
    }

    /**
     * Pago total o abono. No puede exceder lo que resta; al llegar a cero queda pagado. Con
     * metodo CAJA el efectivo entra como PAGO_FALTANTE al corte abierto elegido (sube su esperado).
     */
    @Transactional
    public FaltanteDto pagar(Long id, PagoFaltanteRequest req, Usuario actor) {
        requerirAdmin(actor);
        buscarEnAlcance(id, actor);
        Faltante f = bloqueoFilas.bloquear(Faltante.class, id, "Faltante no encontrado");
        if (f.getEstado() == EstadoFaltante.PAGADO) throw new IllegalStateException("Este faltante ya esta pagado");
        MetodoPagoFaltante metodo;
        try {
            metodo = MetodoPagoFaltante.valueOf(req.metodo());
        } catch (Exception e) {
            throw new IllegalArgumentException("Metodo de pago no valido");
        }
        BigDecimal restante = f.getRestante();
        if (req.monto().compareTo(restante) > 0) {
            throw new IllegalStateException("El monto excede lo que resta del faltante (" + MONEDA.format(restante) + ")");
        }
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());

        PagoFaltante pago = new PagoFaltante();
        pago.setFaltante(f);
        pago.setMonto(req.monto());
        pago.setMetodo(metodo);
        pago.setReferencia(blankToNull(req.referencia()));
        pago.setComprobanteUrl(RutaComprobante.normalizar(req.comprobanteUrl()));
        pago.setRegistradoPor(actorRef);

        if (metodo == MetodoPagoFaltante.CAJA) {
            if (req.corteId() == null) throw new IllegalStateException("Elige la caja a la que entra el dinero");
            CorteCaja corte = java.util.Optional.of(bloqueoFilas.bloquear(CorteCaja.class, req.corteId(), "Corte de caja no encontrado"))
                    .filter(c -> c.getCentro().getId().equals(f.getCentro().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Corte de caja no encontrado"));
            if (corte.getEstado() != EstadoCorteCaja.ABIERTO) throw new IllegalStateException("El corte elegido ya esta cerrado");
            if (!movimientoService.esAdminDelCorte(corte, actor)) throw new IllegalStateException("Esa caja es de otra sucursal");
            MovimientoEfectivo m = new MovimientoEfectivo();
            m.setCentro(corte.getCentro());
            m.setCajaRegistradora(corte.getCajaRegistradora());
            m.setCorteCaja(corte);
            m.setTipo(TipoMovimientoEfectivo.PAGO_FALTANTE);
            m.setMonto(req.monto());
            m.setPersona(f.getPersona());
            String origen = f.getCorteOrigen() != null ? " (faltante del corte #" + f.getCorteOrigen().getId() + ")" : "";
            m.setConcepto(truncar("Pago de faltante de " + f.getPersona().getNombre() + origen, 150));
            m.setReferencia(pago.getReferencia());
            m.setComprobanteUrl(pago.getComprobanteUrl());
            m.setRegistradoPor(actorRef);
            m.setOcurridoEn(LocalDateTime.now());
            m.setFaltanteId(f.getId());
            pago.setMovimientoEfectivo(movimientoRepository.save(m));
        }
        pagoRepository.save(pago);

        f.setAbonado(f.getAbonado().add(req.monto()));
        f.setEstado(f.getRestante().signum() == 0 ? EstadoFaltante.PAGADO : EstadoFaltante.PARCIAL);
        return toDto(faltanteRepository.save(f));
    }

    private Faltante buscarEnAlcance(Long id, Usuario actor) {
        Faltante f = faltanteRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(tenantScope.scopeId(actor)))
                .orElseThrow(() -> new ResourceNotFoundException("Faltante no encontrado"));
        CorteCaja origen = f.getCorteOrigen();
        if (origen != null && origen.getCajaRegistradora() != null && !movimientoService.esAdminDeCaja(origen.getCajaRegistradora(), actor)) {
            throw new ResourceNotFoundException("Faltante no encontrado");
        }
        return f;
    }

    private void requerirAdmin(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) {
            throw new IllegalStateException("Solo un administrador puede ver o cobrar faltantes");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String truncar(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    public FaltanteDto toDto(Faltante f) {
        CorteCaja c = f.getCorteOrigen();
        return new FaltanteDto(f.getId(), f.getPersona().getId(), f.getPersona().getNombre(), f.getMonto(), f.getAbonado(),
                f.getRestante(), f.getEstado().name(), f.getOrigen().name(), f.getMotivo(),
                c != null ? c.getId() : null,
                c != null && c.getCajaRegistradora() != null ? c.getCajaRegistradora().getNombre() : null,
                f.getCreadoPor() != null ? f.getCreadoPor().getNombre() : null, f.getCreatedAt());
    }

    private PagoFaltanteDto toDto(PagoFaltante p) {
        MovimientoEfectivo m = p.getMovimientoEfectivo();
        return new PagoFaltanteDto(p.getId(), p.getMonto(), p.getMetodo().name(),
                m != null && m.getCorteCaja() != null ? m.getCorteCaja().getId() : null,
                p.getReferencia(), p.getComprobanteUrl(),
                p.getRegistradoPor() != null ? p.getRegistradoPor().getNombre() : null, p.getCreatedAt());
    }
}
