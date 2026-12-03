package com.nexora.sport.service;

import com.nexora.sport.dto.PagoMembresiaDto;
import com.nexora.sport.dto.PagoMembresiaRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.CorteCajaRepository;
import com.nexora.sport.repository.MembresiaRepository;
import com.nexora.sport.repository.MovimientoFinancieroRepository;
import com.nexora.sport.repository.PagoMembresiaRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Pagos y abonos de una Membresia. Cada pago VALIDO se integra con Caja en la MISMA
 * transaccion (ver CajaService#registrarIngresoDeMembresia) para que nunca quede un
 * pago guardado sin su movimiento, o viceversa (seccion 20 del encargo). Cancelar un
 * pago nunca lo borra: se marca CANCELADO y se anula (soft-void) su movimiento
 * hermano en Caja (seccion 21).
 */
@Service
public class PagoMembresiaService {

    private final PagoMembresiaRepository pagoMembresiaRepository;
    private final MembresiaRepository membresiaRepository;
    private final CajaService cajaService;
    private final TenantScope tenantScope;
    private final NotificacionService notificacionService;
    private final MovimientoFinancieroRepository movimientoFinancieroRepository;
    private final CorteCajaRepository corteCajaRepository;
    private final CancelacionEnCaja cancelacionEnCaja;
    private final CreditoService creditoService;

    public PagoMembresiaService(PagoMembresiaRepository pagoMembresiaRepository, MembresiaRepository membresiaRepository,
                                 CajaService cajaService, TenantScope tenantScope, NotificacionService notificacionService,
                                 MovimientoFinancieroRepository movimientoFinancieroRepository,
                                 CorteCajaRepository corteCajaRepository, CancelacionEnCaja cancelacionEnCaja,
                                 CreditoService creditoService) {
        this.creditoService = creditoService;
        this.corteCajaRepository = corteCajaRepository;
        this.cancelacionEnCaja = cancelacionEnCaja;
        this.pagoMembresiaRepository = pagoMembresiaRepository;
        this.membresiaRepository = membresiaRepository;
        this.cajaService = cajaService;
        this.tenantScope = tenantScope;
        this.notificacionService = notificacionService;
        this.movimientoFinancieroRepository = movimientoFinancieroRepository;
    }

    /**
     * Registra el anticipo de un apartado de plan (tienda publica) como primer pago de la
     * membresia creada al convertirlo. A diferencia de registrarPagoInterno, NO crea un
     * movimiento nuevo en Caja: el anticipo ya entro a Caja al apartarse (ver
     * CajaService#registrarIngresoDeApartadoPlan) -- el pago se liga a ESE movimiento, asi
     * el ingreso no se duplica y cancelar este pago lo anula igual que cualquier otro.
     * Tampoco aplica la regla de "plan sin abonos": el anticipo ya se cobro de todas formas.
     */
    @Transactional
    public PagoMembresia registrarAnticipoApartado(Usuario actor, Membresia m, BigDecimal monto, MetodoPago metodo, Long movimientoFinancieroId) {
        if (monto == null || monto.compareTo(BigDecimal.ZERO) <= 0) return null;
        BigDecimal saldo = calcularSaldo(m);
        if (monto.compareTo(saldo) > 0) {
            throw new IllegalArgumentException("El anticipo ($" + monto + ") es mayor que el total de la membresia ($"
                    + m.getPrecioFinal() + "); reduce el descuento");
        }
        PagoMembresia pago = new PagoMembresia();
        pago.setMembresia(m);
        pago.setMonto(monto);
        pago.setMetodoPago(metodo);
        if (movimientoFinancieroId != null) {
            pago.setMovimientoFinanciero(movimientoFinancieroRepository.getReferenceById(movimientoFinancieroId));
        }
        pago.setRegistradoPor(actor);
        pago = pagoMembresiaRepository.save(pago);
        notificacionService.notificarPago(m, pago, true, calcularSaldo(m));
        return pago;
    }

    @Transactional(readOnly = true)
    public List<PagoMembresiaDto> listarPorMembresia(Usuario actor, Long membresiaId) {
        Membresia m = buscarDelCentro(membresiaId, tenantScope.scopeId(actor));
        return pagoMembresiaRepository.findByMembresiaIdOrderByFechaDescCreatedAtDesc(m.getId()).stream()
                .map(this::toDto).toList();
    }

    public BigDecimal calcularSaldo(Membresia m) {
        return m.getPrecioFinal().subtract(pagoMembresiaRepository.sumValidoByMembresiaId(m.getId()));
    }

    public BigDecimal calcularTotalPagado(Membresia m) {
        return pagoMembresiaRepository.sumValidoByMembresiaId(m.getId());
    }

    @Transactional
    public PagoMembresiaDto registrarPago(Usuario actor, Long membresiaId, PagoMembresiaRequest request) {
        Long centroId = tenantScope.scopeId(actor);
        Membresia m = buscarDelCentro(membresiaId, centroId);
        // El monto es lo que entrego el cliente: en efectivo puede pasar del saldo (se le da cambio).
        return toDto(registrarPagoConRecibido(actor, centroId, m, request.monto(), request.metodoPago()));
    }

    /**
     * Cobro en mostrador con lo que ENTREGO el cliente: en efectivo puede entregar mas de lo
     * que debe -- se abona solo hasta el saldo y la diferencia es su cambio (queda en el pago
     * para el ticket). En tarjeta/transferencia no hay cambio: el monto no puede pasar del saldo.
     */
    @Transactional
    public PagoMembresia registrarPagoConRecibido(Usuario actor, Long centroId, Membresia m,
                                                  BigDecimal montoRecibido, String metodoPagoStr) {
        MetodoPago metodo = metodoPagoStr != null ? MetodoPago.valueOf(metodoPagoStr) : MetodoPago.EFECTIVO;
        if (metodo != MetodoPago.EFECTIVO) {
            return registrarPagoInterno(actor, centroId, m, montoRecibido, metodoPagoStr);
        }
        BigDecimal saldo = calcularSaldo(m);
        if (saldo.signum() <= 0) throw new IllegalStateException("Esta membresia ya esta pagada");
        BigDecimal aplicado = montoRecibido.min(saldo);
        PagoMembresia pago = registrarPagoInterno(actor, centroId, m, aplicado, metodoPagoStr);
        pago.setMontoRecibido(montoRecibido);
        pago.setCambio(montoRecibido.subtract(aplicado));
        return pagoMembresiaRepository.save(pago);
    }

    /** Usado tambien por MembresiaService al contratar/renovar con pago inicial, para no duplicar las validaciones de abono. */
    @Transactional
    public PagoMembresia registrarPagoInterno(Usuario actor, Long centroId, Membresia m, BigDecimal monto, String metodoPagoStr) {
        // A credito solo se paga al renovar (registrarACredito): aqui seria un pago sin dinero.
        if (MetodoPago.CREDITO.name().equals(metodoPagoStr)) {
            throw new IllegalArgumentException("Este pago no se puede hacer a crédito");
        }
        if (m.getEstado() == EstadoMembresia.CANCELADA) {
            throw new IllegalStateException("No se puede registrar un pago en una membresia cancelada");
        }
        if (monto == null || monto.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("El monto del pago debe ser mayor a cero");
        }
        BigDecimal saldo = calcularSaldo(m);
        if (saldo.signum() <= 0) {
            throw new IllegalStateException("Esta membresia ya esta pagada");
        }
        if (monto.compareTo(saldo) > 0) {
            throw new IllegalArgumentException("El monto ($" + monto + ") no puede exceder el saldo pendiente ($" + saldo + ")");
        }
        // Interruptor del super admin: apagado, ninguna membresia se cobra con tarjeta.
        if (MetodoPago.TARJETA.name().equals(metodoPagoStr) && !m.getCentro().isApartadosPagoTarjeta()) {
            throw new IllegalStateException("El pago con tarjeta está deshabilitado en las membresías");
        }
        boolean esPrimerPago = pagoMembresiaRepository.countByMembresiaIdAndEstado(m.getId(), EstadoPago.VALIDO) == 0;
        if (monto.compareTo(saldo) < 0) {
            MembresiaPlan plan = m.getPlan();
            if (!plan.isPermiteAbonos()) {
                throw new IllegalArgumentException("Este plan no permite abonos; el pago debe cubrir el total del saldo ($" + saldo + ")");
            }
            if (esPrimerPago && plan.getMontoMinimoAbono() != null && monto.compareTo(plan.getMontoMinimoAbono()) < 0) {
                throw new IllegalArgumentException("El pago inicial minimo para este plan es $" + plan.getMontoMinimoAbono());
            }
        }

        MetodoPago metodo = metodoPagoStr != null ? MetodoPago.valueOf(metodoPagoStr) : MetodoPago.EFECTIVO;
        // Todo cobro queda en el corte abierto de quien cobra, sin importar el metodo de pago:
        // sin corte no se cobra (homologado con DemoPV, SaleService#create).
        CorteCaja corte = corteCajaRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO)
                .orElseThrow(() -> new IllegalStateException("Debes abrir un corte de caja antes de registrar pagos"));
        MovimientoFinanciero movimiento = cajaService.registrarIngresoDeMembresia(centroId, m, monto, metodo, actor);

        PagoMembresia pago = new PagoMembresia();
        pago.setMembresia(m);
        pago.setMonto(monto);
        pago.setMetodoPago(metodo);
        pago.setMovimientoFinanciero(movimiento);
        pago.setRegistradoPor(actor);
        pago.setCorteCaja(corte);
        pago = pagoMembresiaRepository.save(pago);

        // La notificacion solo se dispara aqui, DESPUES de que el pago y su movimiento en
        // Caja ya se confirmaron (seccion 10 del encargo). Nunca antes.
        notificacionService.notificarPago(m, pago, esPrimerPago, calcularSaldo(m));
        return pago;
    }

    /**
     * Lo que se deja a credito de una membresia: queda cubierta y el monto pasa a la cuenta del
     * alumno. No entra dinero: sin corte y sin ingreso (el ingreso son sus abonos).
     */
    @Transactional
    public PagoMembresia registrarACredito(Usuario actor, Membresia m, Alumno alumno, BigDecimal monto, boolean conIdentificacion, String motivo) {
        PagoMembresia pago = new PagoMembresia();
        pago.setMembresia(m);
        pago.setMonto(monto);
        pago.setMetodoPago(MetodoPago.CREDITO);
        pago.setRegistradoPor(actor);
        pago = pagoMembresiaRepository.save(pago);
        creditoService.registrarMembresia(pago, alumno, conIdentificacion, motivo, actor);
        return pago;
    }

    @Transactional
    public PagoMembresiaDto cancelarPago(Usuario actor, Long membresiaId, Long pagoId, String motivo) {
        if (!com.nexora.sport.security.PermisoEvaluator.tiene(actor, com.nexora.sport.model.Permiso.PAGOS_CANCELAR)) {
            throw new IllegalStateException("No tienes permiso para cancelar pagos");
        }
        Long centroId = tenantScope.scopeId(actor);
        Membresia m = buscarDelCentro(membresiaId, centroId);
        PagoMembresia pago = pagoMembresiaRepository.findById(pagoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado"));
        if (!pago.getMembresia().getId().equals(m.getId())) {
            throw new ResourceNotFoundException("Pago no encontrado");
        }
        if (pago.getEstado() == EstadoPago.CANCELADO) {
            throw new IllegalStateException("Este pago ya esta cancelado");
        }
        cancelacionEnCaja.aplicar(pago.getCorteCaja(), pago.getMetodoPago(), pago.getMonto(),
                "Devolución pago de membresía #" + pago.getId() + " · " + m.getAlumno().getNombre(),
                actor, null, pago.getId());
        if (pago.getMetodoPago() == MetodoPago.CREDITO) creditoService.cancelarPorPagoMembresia(pago, actor, motivo);
        pago.setEstado(EstadoPago.CANCELADO);
        pago.setMotivoCancelacion(motivo);
        pago.setCanceladoEn(LocalDateTime.now());
        pago.setCanceladoPor(actor);
        if (pago.getMovimientoFinanciero() != null) {
            cajaService.anularMovimiento(pago.getMovimientoFinanciero().getId(), actor);
        }
        return toDto(pagoMembresiaRepository.save(pago));
    }

    private Membresia buscarDelCentro(Long membresiaId, Long centroId) {
        Membresia m = membresiaRepository.findById(membresiaId)
                .orElseThrow(() -> new ResourceNotFoundException("Membresia no encontrada"));
        if (!m.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Membresia no encontrada");
        }
        return m;
    }

    public PagoMembresiaDto toDto(PagoMembresia p) {
        return new PagoMembresiaDto(
                p.getId(), p.getMembresia().getId(), p.getMonto(), p.getMetodoPago().name(), p.getFecha(),
                p.getEstado().name(), p.getRegistradoPor() != null ? p.getRegistradoPor().getNombre() : null,
                p.getMotivoCancelacion(), p.getCanceladoEn(),
                p.getCanceladoPor() != null ? p.getCanceladoPor().getNombre() : null, p.getCreatedAt()
        );
    }
}
