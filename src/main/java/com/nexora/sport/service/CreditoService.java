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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Creditos (fiado) a alumnos. Solo funciona si el centro tiene el modulo activo
 * (Centro#creditosActivo, en Configuracion del centro).
 *
 *  - En el POS, con metodo CREDITO, se escanea el QR del alumno; si no lo trae, se busca por nombre
 *    y telefono y quien vende confirma que valido su identificacion oficial (queda registrado). La venta queda como CARGO en su cuenta y lo que deje en ese momento
 *    como ABONO (VentaService#crear llama a validarVenta y registrarVenta).
 *  - En "Creditos" se ven las cuentas con saldo y se cobran abonos.
 *
 * Un abono entra al corte de caja abierto de quien lo cobra (obligatorio con cualquier metodo) y
 * genera su ingreso en el libro de Caja. La venta a credito no genera ingreso: el ingreso es
 * lo que se va cobrando.
 */
@Service
public class CreditoService {

    /** Para que las reglas de credito a plazo sepan si el credito es de un producto o de una membresia. */
    public enum TipoCredito { PRODUCTO, MEMBRESIA }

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

    /** Cuenta del alumno de un QR escaneado (POS), con sus intereses al dia. */
    @Transactional
    public CuentaDto cuentaPorQr(Usuario actor, String qr) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_OTORGAR, Permiso.CREDITOS_COBRAR, Permiso.CREDITOS_VER);
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoPorQr(centro, qr).getId(), "Alumno no encontrado");
        cargarIntereses(centro, alumno);
        cargarMora(centro, alumno);
        return cuenta(centro, alumno);
    }

    /** Alumno sin QR: deben coincidir su nombre y su telefono completo. */
    @Transactional(readOnly = true)
    public List<AlumnoCreditoDto> buscarAlumnos(Usuario actor, String nombreBuscado, String telefonoBuscado) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_OTORGAR);
        String nombre = java.text.Normalizer.normalize(nombreBuscado == null ? "" : nombreBuscado, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[%_\\\\]", "").replaceAll("\\s+", " ").trim();
        String telefono = com.nexora.sport.util.Telefono.clave(telefonoBuscado);
        if (nombre.length() < 3 || !com.nexora.sport.util.Telefono.completo(telefonoBuscado)) {
            throw new IllegalArgumentException("Captura el nombre y el teléfono completo del alumno");
        }
        return alumnoRepository.buscarParaCredito(centro.getId(), nombre, telefono,
                        org.springframework.data.domain.PageRequest.of(0, 8)).stream()
                .map(CreditoService::paraIdentificar)
                .toList();
    }

    private static AlumnoCreditoDto paraIdentificar(Alumno a) {
        return new AlumnoCreditoDto(a.getId(), a.getNombre(), a.getFotoUrl(), a.getTelefono(), a.getFechaNacimiento(),
                a.isMenorDeEdad(), a.getTutorNombre(), a.getTutorFechaNacimiento());
    }

    /** Cuenta del alumno sin QR (POS), con sus intereses al dia. */
    @Transactional
    public CuentaDto cuentaPorAlumno(Usuario actor, Long alumnoId) {
        Centro centro = centroConModulo(actor);
        exigirAlguno(actor, Permiso.CREDITOS_OTORGAR);
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoVigente(centro, alumnoId).getId(), "Alumno no encontrado");
        cargarIntereses(centro, alumno);
        cargarMora(centro, alumno);
        return cuenta(centro, alumno);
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
     * Valida una venta a credito ANTES de guardarla: modulo activo, permiso, alumno del centro (por
     * su QR, o por id si quien vende valido su identificacion),
     * centro, lo que deja no pasa del total y la deuda resultante no pasa del limite.
     *
     * @return el alumno, ya bloqueado (dos ventas a la vez no se saltan el limite)
     */
    public Alumno validarVenta(Usuario actor, String qr, Long alumnoId, Boolean identificacionValidada,
                               BigDecimal total, BigDecimal abono) {
        return validarVenta(actor, qr, alumnoId, identificacionValidada, total, abono, TipoCredito.PRODUCTO);
    }

    public Alumno validarVenta(Usuario actor, String qr, Long alumnoId, Boolean identificacionValidada,
                               BigDecimal total, BigDecimal abono, TipoCredito tipoCredito) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_OTORGAR)) {
            throw new IllegalStateException("No tienes permiso para vender a crédito");
        }
        Alumno encontrado;
        if (qr != null && !qr.isBlank()) {
            encontrado = alumnoPorQr(centro, qr);
        } else if (alumnoId != null) {
            if (!Boolean.TRUE.equals(identificacionValidada)) {
                throw new IllegalArgumentException("Valida la identificación oficial del alumno y marca la casilla para darle crédito sin su QR");
            }
            encontrado = alumnoVigente(centro, alumnoId);
            if (encontrado.getTelefono() == null || encontrado.getTelefono().isBlank()) {
                throw new IllegalArgumentException(encontrado.getNombre() + " no tiene teléfono registrado: captúralo en su ficha o usa su QR");
            }
        } else {
            throw new IllegalArgumentException("Escanea el QR del alumno al que se le da crédito, o búscalo por nombre y teléfono");
        }
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, encontrado.getId(), "Alumno no encontrado");
        cargarIntereses(centro, alumno);
        cargarMora(centro, alumno);
        // En orden: 1) que el dueño le haya dado credito, 2) que no haya llegado a su limite.
        BigDecimal saldo = movimientoRepository.saldo(alumno.getId());
        Bloqueo bloqueo = bloqueo(centro, alumno, saldo, tipoCredito,
                centro.isCreditoPlazosActivo() ? movimientosDe(alumno) : null);
        if (bloqueo != null) throw new IllegalStateException(bloqueo.mensaje());
        BigDecimal deja = abono != null ? abono : BigDecimal.ZERO;
        if (deja.signum() < 0 || deja.compareTo(total) > 0) {
            throw new IllegalArgumentException("Lo que deja no puede ser mayor al total de la venta");
        }
        BigDecimal aCredito = total.subtract(deja);
        // Credito a plazo de producto: el dia limite solo se otorga si se liquida ese mismo dia.
        if (tipoCredito == TipoCredito.PRODUCTO && centro.isCreditoPlazosActivo()
                && LocalDate.now().getDayOfWeek() == centro.diaPagoProductoCredito() && aCredito.signum() > 0) {
            String dia = nombreDia(centro.diaPagoProductoCredito());
            throw new IllegalStateException("El " + dia + " es el día límite de pago: el crédito de productos debe liquidarse hoy mismo. "
                    + "Pide que deje el total o cóbralo de contado.");
        }
        BigDecimal deudaFinal = saldo.add(aCredito).add(interesDeVenta(centro, aCredito));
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
        cargo.setNota("Venta #" + venta.getId() + (Boolean.TRUE.equals(venta.getCreditoConIdentificacion())
                ? " · sin QR: validó su identificación oficial quien registró la venta" : ""));
        if (venta.getCentro().isCreditoPlazosActivo()) {
            cargo.setVenceEl(proximoDiaPago(LocalDate.now(), venta.getCentro().diaPagoProductoCredito()));
        }
        movimientoRepository.save(cargo);
        if (venta.getCreditoInteres() != null && venta.getCreditoInteres().signum() > 0) {
            MovimientoCredito interes = nuevo(venta.getCentro(), alumno, TipoMovimientoCredito.INTERES, venta.getCreditoInteres(), actor);
            interes.setVentaId(venta.getId());
            interes.setNota("Interés de la venta #" + venta.getId());
            movimientoRepository.save(interes);
        }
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

    /**
     * Membresia renovada (o apartado dado de alta) a credito: lo que no pago queda como CARGO en su cuenta (mas el interes por
     * compra si el centro lo cobra). Antes hay que pasar por validarVenta.
     */
    public void registrarMembresia(PagoMembresia pago, Alumno alumno, boolean conIdentificacion, String motivo, Usuario actor) {
        String concepto = motivo + ": " + pago.getMembresia().getPlanNombreSnapshot();
        Centro centro = alumno.getCentro();
        MovimientoCredito cargo = nuevo(centro, alumno, TipoMovimientoCredito.CARGO, pago.getMonto(), actor);
        cargo.setPagoMembresiaId(pago.getId());
        cargo.setNota(conIdentificacion ? concepto + " · sin QR: validó su identificación oficial quien la registró" : concepto);
        MembresiaPlan plan = pago.getMembresia() != null ? pago.getMembresia().getPlan() : null;
        if (centro.isCreditoPlazosActivo() && centro.planElegibleCredito(plan)) {
            LocalDate hoy = LocalDate.now();
            int plazo = centro.getCreditoMembresiaPlazoMeses() != null ? centro.getCreditoMembresiaPlazoMeses() : 1;
            int max = centro.getCreditoMembresiaPlazoMaxMeses() != null ? centro.getCreditoMembresiaPlazoMaxMeses() : 2;
            cargo.setVenceEl(hoy.plusMonths(plazo));
            cargo.setLimiteEl(hoy.plusMonths(max));
        }
        movimientoRepository.save(cargo);
        BigDecimal interes = interesDeVenta(centro, pago.getMonto());
        if (interes.signum() > 0) {
            MovimientoCredito i = nuevo(centro, alumno, TipoMovimientoCredito.INTERES, interes, actor);
            i.setPagoMembresiaId(pago.getId());
            i.setNota("Interés de " + concepto);
            movimientoRepository.save(i);
        }
    }

    /** Al cancelar ese pago a credito se quita de su cuenta; los abonos que ya hizo se quedan. */
    public void cancelarPorPagoMembresia(PagoMembresia pago, Usuario actor, String motivo) {
        String m = motivo != null && !motivo.isBlank() ? motivo.trim() : "Pago de membresía cancelado";
        for (MovimientoCredito c : movimientoRepository.findByPagoMembresiaIdAndCanceladoFalse(pago.getId())) marcarCancelado(c, actor, m);
    }

    // ------------------------------------------------------------ cobrar

    @Transactional
    public MovimientoDto abonar(Usuario actor, Long alumnoId, AbonoRequest req) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_COBRAR)) {
            throw new IllegalStateException("No tienes permiso para cobrar créditos");
        }
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoDelCentro(centro, alumnoId).getId(), "Alumno no encontrado");
        cargarIntereses(centro, alumno);
        cargarMora(centro, alumno);
        BigDecimal saldo = movimientoRepository.saldo(alumno.getId());
        if (saldo.signum() <= 0) throw new IllegalStateException(alumno.getNombre() + " no tiene deuda pendiente");
        if (req.monto().compareTo(saldo) > 0) {
            throw new IllegalArgumentException("El abono no puede ser mayor a lo que debe (" + MONEDA.format(saldo) + ")");
        }
        MetodoPago metodo = metodoAbono(req.metodoPago());
        MetodosCobro.validar(centro, metodo);
        CorteCaja corte = corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO)
                .orElseThrow(() -> new IllegalStateException("Debes abrir un corte de caja antes de registrar abonos"));
        Sucursal sucursal = corte.getCajaRegistradora() != null ? corte.getCajaRegistradora().getSucursal() : null;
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

    /** Perdona un interes por deuda. El de una compra se cancela junto con su venta. */
    @Transactional
    public MovimientoDto perdonarInteres(Usuario actor, Long interesId, String motivo) {
        Centro centro = centroConModulo(actor);
        if (!tenantScope.isSupervisorOSuperior(actor)) throw new IllegalStateException("Solo el dueño puede perdonar intereses");
        MovimientoCredito m = bloqueoFilas.bloquear(MovimientoCredito.class, interesId, "Interés no encontrado");
        if (!m.getCentro().getId().equals(centro.getId()) || m.getTipo() != TipoMovimientoCredito.INTERES || m.getVentaId() != null
                || m.getPagoMembresiaId() != null) {
            throw new ResourceNotFoundException("Interés no encontrado");
        }
        if (m.isCancelado()) throw new IllegalStateException("Este interés ya está perdonado");
        marcarCancelado(m, actor, motivo.trim());
        return toDto(m);
    }

    // ------------------------------------------------------------ autorizacion e intereses

    /** El dueño (o a quien le dio CREDITOS_AUTORIZAR) decide que alumnos pueden comprar a credito. */
    @Transactional
    public CuentaDto autorizar(Usuario actor, Long alumnoId, boolean autorizado) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_AUTORIZAR)) {
            throw new IllegalStateException("No tienes permiso para decidir qué alumnos tienen crédito");
        }
        Alumno alumno = alumnoDelCentro(centro, alumnoId);
        if (autorizado) exigirDatosParaCredito(alumno);
        alumno.setCreditoAutorizado(autorizado);
        alumno.setCreditoAutorizadoPor(actor.getId());
        alumno.setCreditoAutorizadoEn(LocalDateTime.now());
        alumnoRepository.save(alumno);
        return cuenta(centro, alumno);
    }

    /**
     * Reactiva el credito de un alumno bloqueado por el tope del credito a plazo ("pagar y pasar a
     * administracion": el dueño decide). Apaga el bloqueo y retira el plazo de los cargos vencidos
     * (su deuda sigue viva, pero ya no vuelve a bloquear ni a generar mora). Solo el dueño / quien
     * tenga CREDITOS_AUTORIZAR.
     */
    @Transactional
    public CuentaDto desbloquearPlazos(Usuario actor, Long alumnoId) {
        Centro centro = centroConModulo(actor);
        if (!PermisoEvaluator.tiene(actor, Permiso.CREDITOS_AUTORIZAR)) {
            throw new IllegalStateException("No tienes permiso para reactivar el crédito de un alumno");
        }
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoDelCentro(centro, alumnoId).getId(), "Alumno no encontrado");
        alumno.setCreditoBloqueadoPlazos(false);
        alumno.setCreditoBloqueadoPlazosEn(null);
        alumno.setCreditoBloqueadoPlazosMotivo(null);
        alumnoRepository.save(alumno);
        for (MovimientoCredito m : movimientosDe(alumno)) {
            if (!m.isCancelado() && m.getTipo() == TipoMovimientoCredito.CARGO
                    && (m.getVenceEl() != null || m.getLimiteEl() != null)) {
                m.setVenceEl(null);
                m.setLimiteEl(null);
                movimientoRepository.save(m);
            }
        }
        return cuenta(centro, alumno);
    }

    /**
     * Para el check-in (kiosco): si el alumno tiene un credito a plazo vencido por el que debe pasar a
     * administracion. NO bloquea el acceso; solo alimenta el aviso. Sin gate de permiso porque lo llama
     * el kiosco publico; recibe el alumno ya cargado para no re-consultarlo.
     */
    @Transactional(readOnly = true)
    public boolean tieneAvisoCreditoVencido(Long alumnoId) {
        if (alumnoId == null) return false;
        return alumnoRepository.findById(alumnoId).map(this::tieneAvisoCreditoVencido).orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean tieneAvisoCreditoVencido(Alumno alumno) {
        Centro centro = alumno != null ? alumno.getCentro() : null;
        if (centro == null || !centro.isCreditoPlazosActivo()) return false;
        if (alumno.isCreditoBloqueadoPlazos()) return true;
        if (movimientoRepository.saldo(alumno.getId()).signum() <= 0) return false;
        return MoraCredito.tieneProductoVencido(movimientosDe(alumno), LocalDate.now());
    }

    /**
     * Para dar credito el alumno debe tener los datos con que se valida su identificacion oficial
     * (INE): correo, telefono, foto y fecha de nacimiento. Si es menor de edad, ademas el nombre y
     * la fecha de nacimiento de su padre o tutor (cuyo telefono es el registrado). Es el respaldo
     * del backend; el mostrador los completa antes (ver Alumnos.jsx).
     */
    private void exigirDatosParaCredito(Alumno alumno) {
        java.util.List<String> faltan = new java.util.ArrayList<>();
        if (enBlanco(alumno.getEmail())) faltan.add("correo");
        if (enBlanco(alumno.getTelefono())) faltan.add("teléfono");
        if (enBlanco(alumno.getFotoUrl())) faltan.add("foto");
        if (alumno.getFechaNacimiento() == null) faltan.add("fecha de nacimiento");
        if (alumno.isMenorDeEdad()) {
            if (enBlanco(alumno.getTutorNombre())) faltan.add("nombre del padre o tutor");
            if (alumno.getTutorFechaNacimiento() == null) faltan.add("fecha de nacimiento del padre o tutor");
        }
        if (!faltan.isEmpty()) {
            throw new IllegalStateException("Para dar crédito primero completa sus datos: " + String.join(", ", faltan) + ".");
        }
    }

    private static boolean enBlanco(String s) {
        return s == null || s.isBlank();
    }

    /** Interes que se suma a la deuda por llevarse {@code aCredito} (0 si el centro no lo cobra). */
    public BigDecimal interesDeVenta(Centro centro, BigDecimal aCredito) {
        return InteresCredito.porcentaje(aCredito, centro.getCreditoInteresVenta());
    }

    @Transactional(readOnly = true)
    public List<Long> alumnosConInteresPorDeuda() {
        return movimientoRepository.alumnosConInteresPorDeuda();
    }

    /** Alumnos con credito a plazo pendiente: para que el job les corra la mora semanal y el bloqueo. */
    @Transactional(readOnly = true)
    public List<Long> alumnosConCreditoPlazo() {
        return movimientoRepository.alumnosConCreditoPlazo();
    }

    @Transactional
    public void actualizarIntereses(Long alumnoId) {
        Alumno alumno = bloqueoFilas.bloquear(Alumno.class, alumnoId, "Alumno no encontrado");
        cargarIntereses(alumno.getCentro(), alumno);
        cargarMora(alumno.getCentro(), alumno);
    }

    /** Carga los intereses por deuda ya cumplidos. El alumno debe venir bloqueado (para no cargarlos dos veces). */
    private void cargarIntereses(Centro centro, Alumno alumno) {
        BigDecimal pct = centro.getCreditoInteresDeuda();
        if (!centro.isCreditosActivo() || pct == null || pct.signum() <= 0 || centro.getCreditoInteresDeudaDias() == null) return;
        var cargos = InteresCredito.pendientes(movimientoRepository.findByAlumnoIdOrderByCreatedAtAscIdAsc(alumno.getId()),
                pct, centro.getCreditoInteresDeudaDias(), centro.getCreditoInteresDeudaDesde(), LocalDateTime.now());
        for (InteresCredito.Cargo c : cargos) {
            MovimientoCredito m = new MovimientoCredito();
            m.setCentro(centro);
            m.setAlumno(alumno);
            m.setTipo(TipoMovimientoCredito.INTERES);
            m.setMonto(c.monto());
            m.setCreatedAt(c.fecha());
            m.setNota("Interés por deuda: " + pct.stripTrailingZeros().toPlainString() + "% de " + MONEDA.format(c.base())
                    + " (" + centro.getCreditoInteresDeudaDias() + " días)");
            movimientoRepository.save(m);
        }
    }

    /**
     * Mora semanal del credito a plazo: por cada membresia a credito vencida carga el extra fijo por
     * cada semana cumplida (hasta el tope), y si paso el tope de meses enciende el bloqueo del credito.
     * El alumno debe venir bloqueado (para no cargar dos veces la misma semana).
     */
    private void cargarMora(Centro centro, Alumno alumno) {
        if (!centro.isCreditoPlazosActivo()) return;
        List<MovimientoCredito> movimientos = movimientosDe(alumno);
        LocalDate hoy = LocalDate.now();
        for (MoraCredito.Cargo c : MoraCredito.pendientes(movimientos, centro.getCreditoMoraSemanal(), hoy)) {
            MovimientoCredito m = new MovimientoCredito();
            m.setCentro(centro);
            m.setAlumno(alumno);
            m.setTipo(TipoMovimientoCredito.INTERES);
            m.setMora(true);
            m.setPagoMembresiaId(c.pagoMembresiaId());
            m.setMonto(c.monto());
            m.setCreatedAt(c.fecha().atStartOfDay());
            m.setNota("Mora semanal del crédito a plazo: " + MONEDA.format(c.monto()));
            movimientoRepository.save(m);
        }
        // Al pasar el tope de meses con la membresia sin liquidar, se bloquea otorgar credito hasta que el dueño lo reactive.
        if (!alumno.isCreditoBloqueadoPlazos() && movimientoRepository.saldo(alumno.getId()).signum() > 0
                && MoraCredito.pasoElTope(movimientos, hoy)) {
            alumno.setCreditoBloqueadoPlazos(true);
            alumno.setCreditoBloqueadoPlazosEn(LocalDateTime.now());
            alumno.setCreditoBloqueadoPlazosMotivo("Membresía a crédito que pasó el plazo máximo sin liquidarse");
            alumnoRepository.save(alumno);
        }
    }

    private List<MovimientoCredito> movimientosDe(Alumno alumno) {
        return movimientoRepository.findByAlumnoIdOrderByCreatedAtAscIdAsc(alumno.getId());
    }

    /** El dia limite de pago de esta semana (hoy si ya es ese dia), para el credito a plazo de productos. */
    static LocalDate proximoDiaPago(LocalDate hoy, DayOfWeek dia) {
        DayOfWeek objetivo = dia != null ? dia : DayOfWeek.FRIDAY;
        int faltan = (objetivo.getValue() - hoy.getDayOfWeek().getValue() + 7) % 7;
        return hoy.plusDays(faltan);
    }

    /** Nombre del dia en español ("viernes") para los mensajes al usuario. */
    private static String nombreDia(DayOfWeek dia) {
        return dia.getDisplayName(java.time.format.TextStyle.FULL, new Locale("es", "MX"));
    }

    private record Bloqueo(String codigo, String mensaje) {}

    /** Por que no se le puede vender a credito; null si se puede. {@code tipo} null = consulta general. */
    private Bloqueo bloqueo(Centro centro, Alumno alumno, BigDecimal saldo, TipoCredito tipo, List<MovimientoCredito> movimientos) {
        if (!alumno.isCreditoAutorizado()) {
            return new Bloqueo("NO_AUTORIZADO", alumno.getNombre() + " no tiene crédito autorizado. Pídele que se acerque al administrador.");
        }
        if (alumno.getEstado() != EstadoAlumno.ACTIVO) {
            return new Bloqueo("INACTIVO", alumno.getNombre() + " no está activo: no se le puede dar crédito");
        }
        // Credito a plazo: el tope de meses de una membresia bloquea cualquier credito hasta que el dueño lo reactive.
        if (centro.isCreditoPlazosActivo() && alumno.isCreditoBloqueadoPlazos()) {
            return new Bloqueo("PLAZOS_TOPE", alumno.getNombre() + " llegó al plazo máximo de su crédito. Pasa a administración: "
                    + "el dueño debe revisar su situación y reactivarle el crédito.");
        }
        // Credito a plazo: un producto vencido (paso su dia limite) con saldo pendiente bloquea solo nuevo credito de productos.
        if (centro.isCreditoPlazosActivo() && tipo == TipoCredito.PRODUCTO && movimientos != null && saldo.signum() > 0
                && MoraCredito.tieneProductoVencido(movimientos, LocalDate.now())) {
            return new Bloqueo("PLAZOS_PRODUCTO", alumno.getNombre() + " tiene un crédito de producto vencido. "
                    + "Debe pagarlo antes de poder darle crédito en más productos.");
        }
        BigDecimal limite = centro.getCreditoLimiteAlumno();
        if (limite != null && saldo.compareTo(limite) >= 0) {
            return new Bloqueo("LIMITE", alumno.getNombre() + " debe " + MONEDA.format(saldo) + " y su límite de crédito es "
                    + MONEDA.format(limite) + ". Primero tiene que abonar para liberar su crédito.");
        }
        return null;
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
        List<MovimientoCredito> movimientos = centro.isCreditoPlazosActivo() ? movimientosDe(alumno) : null;
        boolean productoVencido = movimientos != null && saldo.signum() > 0 && MoraCredito.tieneProductoVencido(movimientos, LocalDate.now());
        Bloqueo bloqueo = bloqueo(centro, alumno, saldo, null, movimientos);
        return new CuentaDto(alumno.getId(), alumno.getNombre(), alumno.getFotoUrl(), alumno.getEstado().name(), saldo, limite, disponible,
                alumno.isCreditoAutorizado(), centro.getCreditoInteresVenta(), bloqueo != null ? bloqueo.codigo() : null,
                bloqueo != null ? bloqueo.mensaje() : null,
                centro.isCreditoPlazosActivo(), alumno.isCreditoBloqueadoPlazos(), productoVencido);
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

    /** Del centro y no borrado: el de un QR ya lo garantiza; por id hay que revisarlo. */
    private Alumno alumnoVigente(Centro centro, Long alumnoId) {
        Alumno a = alumnoDelCentro(centro, alumnoId);
        if (a.getDeletedAt() != null) throw new ResourceNotFoundException("Alumno no encontrado");
        return a;
    }

    private Alumno alumnoDelCentro(Centro centro, Long alumnoId) {
        return alumnoRepository.findById(alumnoId)
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centro.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
    }

    private MovimientoDto toDto(MovimientoCredito m) {
        return new MovimientoDto(m.getId(), m.getTipo().name(), m.getMonto(), m.getVentaId(), m.getPagoMembresiaId(),
                m.getMetodoPago() != null ? m.getMetodoPago().name() : null, m.getMontoRecibido(), m.getCambio(),
                m.getCorteCaja() != null ? m.getCorteCaja().getId() : null, m.getNota(),
                m.getRegistradoPor() != null ? m.getRegistradoPor().getNombre() : null, m.getCreatedAt(), m.isCancelado(),
                m.getCanceladoEn(), m.getCanceladoPor() != null ? m.getCanceladoPor().getNombre() : null, m.getMotivoCancelacion(),
                m.getVenceEl(), m.isMora());
    }
}
