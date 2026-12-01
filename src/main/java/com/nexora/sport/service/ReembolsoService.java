package com.nexora.sport.service;

import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.dto.PagarReembolsoRequest;
import com.nexora.sport.dto.ReembolsoDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.ReembolsoRepository;
import com.nexora.sport.repository.UsuarioRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Reembolsos (homologado con DemoPV#ReimbursementService): lo que el centro le debe a quien puso
 * efectivo de su bolsa en una caja. Pagar nunca es solo "marcar como pagado": se indica de donde
 * salio el dinero -- de la caja de un corte abierto (queda una salida en ese corte) o por fuera
 * (queda la constancia de quien lo pago, cuando y como).
 *
 * La lista la ve cualquiera de la seccion (el cajero elige el reembolso a pagar desde su caja);
 * pagar desde aqui, solo administradores.
 */
@Service
public class ReembolsoService {

    private final ReembolsoRepository reembolsoRepository;
    private final UsuarioRepository usuarioRepository;
    private final MovimientoEfectivoService movimientoService;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;

    public ReembolsoService(ReembolsoRepository reembolsoRepository, UsuarioRepository usuarioRepository,
                            MovimientoEfectivoService movimientoService, TenantScope tenantScope, BloqueoFilas bloqueoFilas) {
        this.reembolsoRepository = reembolsoRepository;
        this.usuarioRepository = usuarioRepository;
        this.movimientoService = movimientoService;
        this.tenantScope = tenantScope;
        this.bloqueoFilas = bloqueoFilas;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReembolsoDto> listar(String estado, Pageable pageable, Usuario actor) {
        EstadoReembolso e = "PAGADO".equals(estado) ? EstadoReembolso.PAGADO : EstadoReembolso.PENDIENTE;
        return PageResponse.of(reembolsoRepository.buscar(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor),
                e, pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public BigDecimal totalPendiente(Usuario actor) {
        return reembolsoRepository.totalPendiente(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor));
    }

    /** Paga un reembolso pendiente, completo. */
    @Transactional
    public ReembolsoDto pagar(Long id, PagarReembolsoRequest req, Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) {
            throw new IllegalStateException("Solo un administrador puede pagar reembolsos desde aqui");
        }
        Reembolso r = reembolsoRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(tenantScope.scopeId(actor)))
                .filter(x -> x.getCorteOrigen() == null || x.getCorteOrigen().getCajaRegistradora() == null
                        || movimientoService.esAdminDeCaja(x.getCorteOrigen().getCajaRegistradora(), actor))
                .orElseThrow(() -> new ResourceNotFoundException("Reembolso no encontrado"));

        if ("CORTE".equals(req.origen())) {
            if (req.corteId() == null) throw new IllegalStateException("Elige la caja de la que sale el dinero");
            movimientoService.pagarReembolsoDesdeCorte(req.corteId(), r.getId(), req.comprobanteUrl(), actor);
            return toDto(reembolsoRepository.findById(id).orElseThrow());
        }
        if (!"EXTERNO".equals(req.origen())) throw new IllegalArgumentException("Origen de pago no valido");

        r = bloqueoFilas.bloquear(Reembolso.class, id, "Reembolso no encontrado");
        if (r.getEstado() != EstadoReembolso.PENDIENTE) throw new IllegalStateException("Este reembolso ya se pago");
        MetodoPagoExterno metodo;
        try {
            metodo = MetodoPagoExterno.valueOf(req.metodo());
        } catch (Exception e) {
            throw new IllegalStateException("Indica el metodo de pago");
        }
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());
        r.setEstado(EstadoReembolso.PAGADO);
        r.setPagadoEn(LocalDateTime.now());
        r.setPagoRegistradoPor(actorRef);
        r.setOrigenPago(OrigenPagoReembolso.EXTERNO);
        r.setMetodoExterno(metodo);
        r.setPagadoExternoPor(req.pagadoPorId() != null
                ? movimientoService.buscarPersona(req.pagadoPorId(), r.getCentro().getId(), actor) : actorRef);
        r.setReferencia(blankToNull(req.referencia()));
        r.setComprobanteUrl(RutaComprobante.normalizar(req.comprobanteUrl()));
        return toDto(reembolsoRepository.save(r));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private ReembolsoDto toDto(Reembolso r) {
        return new ReembolsoDto(r.getId(), r.getPersona().getId(), r.getPersona().getNombre(), r.getMonto(), r.getMotivo(),
                r.getCorteOrigen() != null ? r.getCorteOrigen().getId() : null, r.getEstado().name(), r.getCreatedAt(),
                r.getPagadoEn(), r.getPagoRegistradoPor() != null ? r.getPagoRegistradoPor().getNombre() : null,
                r.getOrigenPago() != null ? r.getOrigenPago().name() : null,
                r.getCortePago() != null ? r.getCortePago().getId() : null,
                r.getMetodoExterno() != null ? r.getMetodoExterno().name() : null,
                r.getPagadoExternoPor() != null ? r.getPagadoExternoPor().getNombre() : null,
                r.getReferencia(), r.getComprobanteUrl());
    }
}
