package com.nexora.sport.service;

import com.nexora.sport.dto.CreditoDtos.*;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.PermisoEvaluator;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Creditos (fiado) a alumnos. Solo funciona si el centro tiene el modulo activo
 * (Centro#creditosActivo, en Configuracion del centro).
 *
 *  - En el POS, con metodo CREDITO, se escanea el QR del alumno (obligatorio: nunca por nombre
 *    o id escrito a mano), la venta queda como CARGO en su cuenta y lo que deje en ese momento
 *    como ABONO (VentaService#crear llama a validarVenta y registrarVenta).
 *  - En "Creditos" se ven las cuentas con saldo y se cobran abonos.
 *
 * Un abono entra al corte de caja abierto de quien lo cobra (en efectivo es obligatorio) y
 * genera su ingreso en el libro de Caja. La venta a credito no genera ingreso: el ingreso es
 * lo que se va cobrando.
 */
@Service
public class CreditoService {

    private static final NumberFormat MONEDA = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));

    private final MovimientoCreditoRepository movimientoRepository;
    private final AlumnoRepository alumnoRepository;
    private final CentroRepository centroRepository;
    private final CorteCajaRepository corteRepository;
    private final UsuarioRepository usuarioRepository;
    private final CajaService cajaService;
    private final CancelacionEnCaja cancelacionEnCaja;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;

    public CreditoService(MovimientoCreditoRepository movimientoRepository, AlumnoRepository alumnoRepository,
                          CentroRepository centroRepository, CorteCajaRepository corteRepository,
                          UsuarioRepository usuarioRepository, CajaService cajaService, CancelacionEnCaja cancelacionEnCaja,
                          TenantScope tenantScope, BloqueoFilas bloqueoFilas) {
        this.movimientoRepository = movimientoRepository;
        this.alumnoRepository = alumnoRepository;
        this.centroRepository = centroRepository;
        this.corteRepository = corteRepository;
        this.usuarioRepository = usuarioRepository;
        this.cajaService = cajaService;
        this.cancelacionEnCaja = cancelacionEnCaja;
        this.tenantScope = tenantScope;
        this.bloqueoFilas = bloqueoFilas;
    }

    // ------------------------------------------------------------ consultas

    /** Cuenta del alumno de un QR escaneado (POS). */
    @Transactional(readOnly = true)
    public CuentaDto cuentaPorQr(Usuario actor, String qr) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_OTORGAR, Permiso.CREDITOS_COBRAR, Permiso.CREDITOS_VER);
        return cuenta(centro, alumnoPorQr(centro, qr));
    }

    @Transactional(readOnly = true)
    public DetalleDto detalle(Usuario actor, Long alumnoId) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_VER);
        Alumno alumno = alumnoDelCentro(centro, alumnoId);
        return new DetalleDto(cuenta(centro, alumno),
                movimientoRepository.findByAlumnoIdOrderByCreatedAtDescIdDesc(alumno.getId()).stream().map(this::toDto).toList());
    }

    @Transactional(readOnly = true)
    public ResumenDto resumen(Usuario actor, String q) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_VER);
        String filtro = q == null ? "" : q.trim(); // vacio = todos (un null aqui truena en PostgreSQL)
        List<DeudorDto> deudores = movimientoRepository.cuentasConSaldo(centro.getId(), filtro).stream()
                .map(r -> new DeudorDto((Long) r[0], (String) r[1], (String) r[2], (BigDecimal) r[3], (LocalDateTime) r[4]))
                .toList();
        BigDecimal total = deudores.stream().map(DeudorDto::saldo).filter(s -> s.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ResumenDto(total, (int) deudores.stream().filter(d -> d.saldo().signum() > 0).count(), deudores);
    }

    /** Lo que debe hoy un alumno (cargos - abonos vigentes). */
    public BigDecimal saldo(Long alumnoId) {
        return movimientoRepository.saldo(alumnoId);
    }

    // ------------------------------------------------------------ venta a credito (VentaService)

    /**
     * Valida una venta a credito ANTES de guardarla: modulo activo, permiso, QR de un alumno del
     * centro, lo que deja no pasa del total y la deuda resultante no pasa del limite.
     *
     * @return el alumno, ya bloqueado (dos ventas a la vez no se saltan el limite)
     */
    public Alumno validarVenta(Usuario actor, String qr, BigDecimal total, BigDecimal abono) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_OTORGAR)) {
            throw new IllegalStateException("No tienes permiso para vender a crédito");
        }
        if (qr == null || qr.isBlank()) throw new IllegalArgumentException("Escanea el QR del alumno al que se le da crédito");
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoPorQr(centro, qr).getId(), "Alumno no encontrado");
        if (alumno.getEstado() != EstadoAlumno.ACTIVO) {
            throw new IllegalStateException(alumno.getNombre() + " no está activo: no se le puede dar crédito");
        }
        BigDecimal deja = abono != null ? abono : BigDecimal.ZERO;
        if (deja.signum() < 0 || deja.compareTo(total) > 0) {
            throw new IllegalArgumentException("Lo que deja no puede ser mayor al total de la venta");
        }
        BigDecimal deudaFinal = movimientoRepository.saldo(alumno.getId()).add(total).subtract(deja);
        BigDecimal limite = centro.getCreditoLimiteAlumno();
        if (limite != null && deudaFinal.compareTo(limite) > 0) {
            throw new IllegalStateException("Con esta compra " + alumno.getNombre() + " debería " + MONEDA.format(deudaFinal)
                    + " y el límite de crédito es " + MONEDA.format(limite) + ". Pide que deje un pago mayor.");
        }
        return alumno;
    }

    /** Registra el cargo de la venta y, si dejo algo, su abono en el corte de quien vende. */
    public void registrarVenta(Venta venta, Alumno alumno, BigDecimal abono, MetodoPago metodoAbono, BigDecimal recibido,
                               CorteCaja corte, Usuario actor) {
        MovimientoCredito cargo = nuevo(venta.getCentro(), alumno, TipoMovimientoCredito.CARGO, venta.getTotal(), actor);
        cargo.setVentaId(venta.getId());
        cargo.setNota("Venta #" + venta.getId());
        movimientoRepository.save(cargo);
        if (abono != null && abono.signum() > 0) {
            MovimientoCredito a = abono(venta.getCentro(), alumno, abono, metodoAbono, recibido, corte, actor,
                    "Abono al comprar (venta #" + venta.getId() + ")", venta.getSucursal());
            a.setVentaId(venta.getId());
            movimientoRepository.save(a);
        }
    }

    /**
     * Al cancelar una venta a credito: se cancela su cargo y lo que se dejo al comprar (ese dinero
     * se regresa segun las reglas de CancelacionEnCaja). Los abonos hechos despues se quedan:
     * fueron pagos a la cuenta, no a esa venta.
     */
    public void cancelarPorVenta(Venta venta, Usuario actor) {
        for (MovimientoCredito m : movimientoRepository.findByVentaIdAndCanceladoFalse(venta.getId())) {
            if (m.getTipo() == TipoMovimientoCredito.ABONO) devolverAbono(m, actor);
            marcarCancelado(m, actor, "Venta #" + venta.getId() + " cancelada");
        }
    }

    // ------------------------------------------------------------ cobrar

    @Transactional
    public MovimientoDto abonar(Usuario actor, Long alumnoId, AbonoRequest req) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_COBRAR)) {
            throw new IllegalStateException("No tienes permiso para cobrar créditos");
        }
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoDelCentro(centro, alumnoId).getId(), "Alumno no encontrado");
        BigDecimal saldo = movimientoRepository.saldo(alumno.getId());
        if (saldo.signum() <= 0) throw new IllegalStateException(alumno.getNombre() + " no tiene deuda pendiente");
        if (req.monto().compareTo(saldo) > 0) {
            throw new IllegalArgumentException("El abono no puede ser mayor a lo que debe (" + MONEDA.format(saldo) + ")");
        }
        MetodoPago metodo = metodoAbono(req.metodoPago());
        CorteCaja corte = corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO).orElse(null);
        if (metodo == MetodoPago.EFECTIVO && corte == null) {
            throw new IllegalStateException("Para cobrar en efectivo abre tu corte de caja: el dinero entra a tu caja");
        }
        Sucursal sucursal = corte != null && corte.getCajaRegistradora() != null ? corte.getCajaRegistradora().getSucursal() : null;
        MovimientoCredito a = abono(centro, alumno, req.monto(), metodo, req.montoRecibido(), corte, actor,
                req.nota() != null && !req.nota().isBlank() ? req.nota().trim() : "Abono a cuenta", sucursal);
        return toDto(movimientoRepository.save(a));
    }

    /** Cancela un abono registrado por error (solo administradores). El dinero se regresa segun CancelacionEnCaja. */
    @Transactional
    public MovimientoDto cancelarAbono(Usuario actor, Long abonoId, String motivo) {
        Centro centro = centroConModulo(actor);
        if (!tenantScope.isAdminOSuperior(actor) || !PermisoEvaluator.tiene(actor, Permiso.CREDITOS_COBRAR)) {
            throw new IllegalStateException("Solo un administrador puede cancelar abonos");
        }
        MovimientoCredito m = bloqueoFilas.bloquear(MovimientoCredito.class, abonoId, "Abono no encontrado");
        if (!m.getCentro().getId().equals(centro.getId()) || m.getTipo() != TipoMovimientoCredito.ABONO) {
            throw new ResourceNotFoundException("Abono no encontrado");
        }
        if (m.isCancelado()) throw new IllegalStateException("Este abono ya está cancelado");
        if (m.getVentaId() != null) {
            throw new IllegalStateException("Este abono se dejó al comprar: se cancela junto con su venta (venta #" + m.getVentaId() + ")");
        }
        devolverAbono(m, actor);
        marcarCancelado(m, actor, motivo.trim());
        return toDto(movimientoRepository.save(m));
    }

    // ------------------------------------------------------------ internos

    private MovimientoCredito abono(Centro centro, Alumno alumno, BigDecimal monto, MetodoPago metodo, BigDecimal recibido,
                                    CorteCaja corte, Usuario actor, String nota, Sucursal sucursal) {
        MovimientoCredito a = nuevo(centro, alumno, TipoMovimientoCredito.ABONO, monto, actor);
        a.setMetodoPago(metodo);
        a.setCorteCaja(corte);
        a.setNota(nota);
        if (metodo == MetodoPago.EFECTIVO) {
            if (recibido == null || recibido.compareTo(monto) < 0) {
                throw new IllegalArgumentException("Lo que entrega en efectivo debe cubrir el pago de " + MONEDA.format(monto));
            }
            a.setMontoRecibido(recibido);
            a.setCambio(recibido.subtract(monto));
        }
        MovimientoFinanciero ingreso = cajaService.registrarIngresoAbonoCredito(centro.getId(), monto, metodo,
                "Abono de crédito - " + alumno.getNombre(), actor, sucursal, alumno);
        a.setMovimientoFinancieroId(ingreso.getId());
        return a;
    }

    private void devolverAbono(MovimientoCredito m, Usuario actor) {
        cancelacionEnCaja.aplicar(m.getCorteCaja(), m.getMetodoPago(), m.getMonto(),
                "Devolución de abono de crédito · " + m.getAlumno().getNombre(), actor, m.getVentaId(), null);
        if (m.getMovimientoFinancieroId() != null) cajaService.anularMovimiento(m.getMovimientoFinancieroId(), actor);
    }

    private void marcarCancelado(MovimientoCredito m, Usuario actor, String motivo) {
        m.setCancelado(true);
        m.setCanceladoEn(LocalDateTime.now());
        m.setCanceladoPor(usuarioRepository.getReferenceById(actor.getId()));
        m.setMotivoCancelacion(motivo.length() > 300 ? motivo.substring(0, 300) : motivo);
        movimientoRepository.save(m);
    }

    private MovimientoCredito nuevo(Centro centro, Alumno alumno, TipoMovimientoCredito tipo, BigDecimal monto, Usuario actor) {
        MovimientoCredito m = new MovimientoCredito();
        m.setCentro(centro);
        m.setAlumno(alumno);
        m.setTipo(tipo);
        m.setMonto(monto);
        m.setRegistradoPor(usuarioRepository.getReferenceById(actor.getId()));
        return m;
    }

    static MetodoPago metodoAbono(String metodo) {
        MetodoPago m;
        try {
            m = MetodoPago.valueOf(metodo);
        } catch (Exception e) {
            throw new IllegalArgumentException("Método de pago no válido");
        }
        if (m != MetodoPago.EFECTIVO && m != MetodoPago.TARJETA && m != MetodoPago.TRANSFERENCIA) {
            throw new IllegalArgumentException("El pago se recibe en efectivo, con tarjeta o por transferencia");
        }
        return m;
    }

    private CuentaDto cuenta(Centro centro, Alumno alumno) {
        BigDecimal saldo = movimientoRepository.saldo(alumno.getId());
        BigDecimal limite = centro.getCreditoLimiteAlumno();
        BigDecimal disponible = limite != null ? limite.subtract(saldo).max(BigDecimal.ZERO) : null;
        return new CuentaDto(alumno.getId(), alumno.getNombre(), alumno.getFotoUrl(), alumno.getEstado().name(), saldo, limite, disponible);
    }

    private Centro centroConModulo(Usuario actor) {
        Centro centro = centroRepository.findById(tenantScope.scopeId(actor))
                .orElseThrow(() -> new ResourceNotFoundException("Centro no encontrado"));
        if (!centro.isCreditosActivo()) {
            throw new IllegalStateException("El módulo de créditos no está activo en este centro (Configuración del centro)");
        }
        return centro;
    }

    private void exigirAlguno(Usuario actor, Permiso... permisos) {
        for (Permiso p : permisos) if (PermisoEvaluator.tiene(actor, p)) return;
        throw new IllegalStateException("No tienes permiso para ver los créditos");
    }

    private Alumno alumnoPorQr(Centro centro, String qr) {
        return alumnoRepository.findByCodigoQrAndDeletedAtIsNull(AlumnoService.normalizarQr(qr))
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centro.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Ningún alumno tiene ese código QR"));
    }

    private Alumno alumnoDelCentro(Centro centro, Long alumnoId) {
        return alumnoRepository.findById(alumnoId)
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centro.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
    }

    private MovimientoDto toDto(MovimientoCredito m) {
        return new MovimientoDto(m.getId(), m.getTipo().name(), m.getMonto(), m.getVentaId(),
                m.getMetodoPago() != null ? m.getMetodoPago().name() : null, m.getMontoRecibido(), m.getCambio(),
                m.getCorteCaja() != null ? m.getCorteCaja().getId() : null, m.getNota(),
                m.getRegistradoPor() != null ? m.getRegistradoPor().getNombre() : null, m.getCreatedAt(), m.isCancelado(),
                m.getCanceladoEn(), m.getCanceladoPor() != null ? m.getCanceladoPor().getNombre() : null, m.getMotivoCancelacion());
    }
}
