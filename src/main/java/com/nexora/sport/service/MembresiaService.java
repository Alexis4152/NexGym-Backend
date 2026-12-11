package com.nexora.sport.service;

import com.nexora.sport.dto.CobroCreditoDto;
import com.nexora.sport.dto.MembresiaAlumnoDto;
import com.nexora.sport.dto.MembresiaDto;
import com.nexora.sport.dto.MembresiaRenovarRequest;
import com.nexora.sport.dto.MembresiaRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.AlumnoRepository;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.CorteCajaRepository;
import com.nexora.sport.repository.MembresiaPlanRepository;
import com.nexora.sport.repository.MembresiaRepository;
import com.nexora.sport.repository.PagoMembresiaRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.repository.UsuarioRepository;
import com.nexora.sport.dto.InicioMembresiaDto;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class MembresiaService {

    private static final int UMBRAL_DIAS_PROXIMA_A_VENCER = ReglaRenovacion.DIAS_ANTES;
    private static final int UMBRAL_CLASES_POR_AGOTARSE = ReglaRenovacion.CLASES_ANTES;

    private final MembresiaRepository membresiaRepository;
    private final MembresiaPlanRepository planRepository;
    private final AlumnoRepository alumnoRepository;
    private final CentroRepository centroRepository;
    private final PagoMembresiaRepository pagoMembresiaRepository;
    private final PagoMembresiaService pagoMembresiaService;
    private final CorteCajaRepository corteCajaRepository;
    private final CreditoService creditoService;
    private final TenantScope tenantScope;
    private final NotificacionService notificacionService;
    private final InicioMembresiaService inicioMembresiaService;
    private final SucursalRepository sucursalRepository;
    private final EscPosTicketService escPosTicketService;
    private final ReglaMembresiasDelAlumno reglaMembresias;
    private final UsuarioRepository usuarioRepository;
    private final BloqueoFilas bloqueoFilas;

    public MembresiaService(MembresiaRepository membresiaRepository, MembresiaPlanRepository planRepository,
                             AlumnoRepository alumnoRepository, CentroRepository centroRepository,
                             PagoMembresiaRepository pagoMembresiaRepository, PagoMembresiaService pagoMembresiaService,
                             CorteCajaRepository corteCajaRepository, CreditoService creditoService,
                             TenantScope tenantScope, NotificacionService notificacionService,
                             InicioMembresiaService inicioMembresiaService, SucursalRepository sucursalRepository,
                             EscPosTicketService escPosTicketService, ReglaMembresiasDelAlumno reglaMembresias,
                             UsuarioRepository usuarioRepository, BloqueoFilas bloqueoFilas) {
        this.bloqueoFilas = bloqueoFilas;
        this.escPosTicketService = escPosTicketService;
        this.reglaMembresias = reglaMembresias;
        this.usuarioRepository = usuarioRepository;
        this.inicioMembresiaService = inicioMembresiaService;
        this.sucursalRepository = sucursalRepository;
        this.membresiaRepository = membresiaRepository;
        this.planRepository = planRepository;
        this.alumnoRepository = alumnoRepository;
        this.centroRepository = centroRepository;
        this.pagoMembresiaRepository = pagoMembresiaRepository;
        this.pagoMembresiaService = pagoMembresiaService;
        this.corteCajaRepository = corteCajaRepository;
        this.creditoService = creditoService;
        this.tenantScope = tenantScope;
        this.notificacionService = notificacionService;
    }

    @Transactional(readOnly = true)
    public PageResponse<MembresiaDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(membresiaRepository.findByCentroId(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    /** Listado de membresias: un renglon por alumno, con la que tiene actualmente. */
    @Transactional(readOnly = true)
    public PageResponse<MembresiaAlumnoDto> listarAlumnos(Usuario actor, String q, Pageable pageable) {
        return PageResponse.of(membresiaRepository.alumnosConMembresia(tenantScope.scopeId(actor), q == null ? "" : q.trim(), pageable),
                this::resumenDeAlumno);
    }

    private MembresiaAlumnoDto resumenDeAlumno(Long alumnoId) {
        List<MembresiaDto> todas = membresiaRepository.historialPorAlumno(alumnoId, LocalDate.now(), Pageable.unpaged()).stream()
                .map(this::toDto).toList();
        MembresiaDto actual = todas.get(0);
        Set<String> vigentes = Set.of(EstadoMembresia.ACTIVA.name(), EstadoMembresia.SUSPENDIDA.name(), EstadoMembresia.PENDIENTE.name());
        List<MembresiaDto> otras = todas.stream().skip(1).filter(m -> vigentes.contains(m.estado())).toList();
        BigDecimal saldo = todas.stream()
                .filter(m -> !EstadoMembresia.CANCELADA.name().equals(m.estado()) && m.saldo().signum() > 0)
                .map(MembresiaDto::saldo).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new MembresiaAlumnoDto(alumnoId, actual.alumnoNombre(), actual, otras, saldo);
    }

    @Transactional(readOnly = true)
    public PageResponse<MembresiaDto> listarPorAlumno(Usuario actor, Long alumnoId, Pageable pageable) {
        Alumno alumno = alumnoRepository.findById(alumnoId)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        if (!alumno.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Alumno no encontrado");
        }
        return PageResponse.of(membresiaRepository.historialPorAlumno(alumnoId, LocalDate.now(), pageable), this::toDto);
    }

    /** La(s) vigencia(s) que representan el estado actual del alumno para su expediente (seccion 25). */
    @Transactional(readOnly = true)
    public List<MembresiaDto> vigentesPorAlumno(Usuario actor, Long alumnoId) {
        Alumno alumno = alumnoRepository.findById(alumnoId)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        if (!alumno.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Alumno no encontrado");
        }
        return membresiaRepository.findVigentesPorAlumnoOrdenadas(alumnoId).stream().map(this::toDto).toList();
    }

    @Transactional
    public MembresiaDto crear(Usuario actor, MembresiaRequest request) {
        // A credito sin dejar pago no entra dinero: no hace falta corte (misma regla que renovar).
        boolean aCredito = MetodoPago.CREDITO.name().equals(request.metodoPago());
        if (!aCredito || request.credito().deja().signum() > 0) assertCorteAbierto(actor);
        Long centroId = tenantScope.scopeId(actor);
        MembresiaPlan plan = buscarPlanDelCentro(request.planId(), centroId);
        validarPlanContratable(plan);
        assertCupoDisponible(plan);
        Alumno alumno = buscarAlumnoDelCentro(request.alumnoId(), centroId);
        boolean avisoCruce = reglaMembresias.validarAlta(alumno, plan, request.aceptaAvisoCruce());

        LocalDate inicio = request.fechaInicio() != null ? request.fechaInicio() : LocalDate.now();
        BigDecimal descuento = validarDescuento(actor, request.descuento(), plan);

        Membresia m = construirMembresia(centroId, alumno, plan, inicio, descuento, request.disciplinaIds(), null);
        registrarAvisoCruce(m, avisoCruce, actor);
        aplicarReglaDeInicioSiAplica(m, centroId, request.fechaInicio(), request.sucursalPreferidaId());
        Alumno conCredito = aCredito ? validarCredito(actor, m, alumno, m.getPrecioFinal(), request.credito()) : null;
        m = membresiaRepository.save(m);

        if (aCredito) {
            cobrarACredito(actor, centroId, m, conCredito, m.getPrecioFinal(), request.credito(), "Membresía nueva");
        } else {
            registrarPagoInicialSiAplica(actor, centroId, m, request.montoPagoInicial(), request.metodoPago());
        }
        notificacionService.notificarMembresiaNueva(m);
        notificacionService.notificarAdminMembresiaNueva(m);
        if (plan.getLimiteAlumnos() != null && membresiaRepository.countVigentesPorPlan(plan.getId()) >= plan.getLimiteAlumnos()) {
            notificacionService.notificarAdminPlanLleno(plan);
        }
        return toDto(m);
    }

    /**
     * Alta de la membresia real al convertir un apartado de plan de la tienda publica (ver
     * ApartadoPlanService#convertir). Mismas reglas que crear(), salvo que:
     *  - el anticipo ya cobrado se registra como primer pago SIN volver a pasar por Caja
     *    (PagoMembresiaService#registrarAnticipoApartado);
     *  - el corte de caja abierto solo se exige si ademas se cobra algo en mostrador
     *    (montoPagoAdicional), porque solo eso genera un ingreso nuevo.
     */
    /**
     * Regla de inicio por disponibilidad de clases (InicioMembresiaService). Solo aplica a
     * altas "de hoy" (sin fecha o con fecha <= hoy): si el staff eligio a proposito una fecha
     * futura (p. ej. empezar el 1o de mes), se respeta tal cual.
     */
    private void aplicarReglaDeInicioSiAplica(Membresia m, Long centroId, LocalDate fechaSolicitada, Long sucursalPreferidaId) {
        LocalDate hoy = LocalDate.now();
        // Fecha futura elegida a proposito (incluye "proximo dia habil" de un plan libre): se respeta
        // tal cual; construirMembresia ya la dejo PENDIENTE con su vigencia.
        if (fechaSolicitada != null && fechaSolicitada.isAfter(hoy)) return;

        // Plan de acceso libre o sin disciplina especifica: no se amarra a una clase. Arranca HOY si
        // el staff lo eligio (o es lo previsto), o el proximo dia habil si hoy el centro no abre.
        if (!inicioMembresiaService.requiereClaseParaIniciar(m.getPlan(), m.getDisciplinas())) {
            InicioMembresiaDto inicio = inicioMembresiaService.calcular(centroId, m.getPlan(), m.getDisciplinas(),
                    resolverSucursalPreferida(centroId, m.getAlumno(), sucursalPreferidaId));
            boolean quiereHoy = fechaSolicitada != null ? fechaSolicitada.equals(hoy) : inicio.permiteInicioHoy();
            LocalDate ini = quiereHoy && inicio.permiteInicioHoy() ? hoy : inicio.fechaInicio();
            m.setFechaInicio(ini);
            m.setFechaFin(calcularFin(m.getPlan(), ini));
            m.setFechaInicioAnticipable(null);
            m.setEstado(ini.isAfter(hoy) ? EstadoMembresia.PENDIENTE : EstadoMembresia.ACTIVA);
            return;
        }

        // Plan por clases con disciplina: regla de clase disponible hoy (arranca al registrar
        // asistencia hoy; si no, el proximo dia habil).
        InicioMembresiaDto inicio = inicioMembresiaService.calcular(centroId, m.getPlan(), m.getDisciplinas(),
                resolverSucursalPreferida(centroId, m.getAlumno(), sucursalPreferidaId));
        m.setFechaInicio(inicio.fechaInicio());
        m.setFechaFin(calcularFin(m.getPlan(), inicio.fechaInicio()));
        m.setFechaInicioAnticipable(inicio.fechaInicioAnticipable());
        m.setEstado(inicio.fechaInicio().isAfter(hoy) ? EstadoMembresia.PENDIENTE : EstadoMembresia.ACTIVA);
    }

    /** Constancia de que recepcion le explico al alumno lo de los horarios (ver ReglaMembresiasDelAlumno). */
    private void registrarAvisoCruce(Membresia m, boolean aplico, Usuario actor) {
        if (!aplico) return;
        m.setAvisoCruceAceptadoEn(LocalDateTime.now());
        m.setAvisoCruceRegistradoPor(usuarioRepository.getReferenceById(actor.getId()));
    }

    /** Sucursal elegida en el formulario, o la sucursal del alumno; null = cualquiera del centro. */
    private Sucursal resolverSucursalPreferida(Long centroId, Alumno alumno, Long sucursalPreferidaId) {
        if (sucursalPreferidaId != null) {
            return sucursalRepository.findById(sucursalPreferidaId)
                    .filter(s -> s.getCentro().getId().equals(centroId))
                    .orElseThrow(() -> new ResourceNotFoundException("Sucursal no encontrada"));
        }
        return alumno.getSucursal();
    }

    /** Vista previa para el formulario: como arrancaria una membresia de este plan si se da de alta ahora. */
    @Transactional(readOnly = true)
    public InicioMembresiaDto previsualizarInicio(Usuario actor, Long alumnoId, Long planId, Set<Long> disciplinaIds,
                                                  Long sucursalPreferidaId) {
        Long centroId = tenantScope.scopeId(actor);
        MembresiaPlan plan = buscarPlanDelCentro(planId, centroId);
        Alumno alumno = alumnoId != null ? buscarAlumnoDelCentro(alumnoId, centroId) : null;
        Set<Disciplina> elegidas = plan.getDisciplinas().stream()
                .filter(d -> disciplinaIds != null && disciplinaIds.contains(d.getId()))
                .collect(Collectors.toSet());
        Sucursal sucursal = sucursalPreferidaId != null || alumno != null
                ? resolverSucursalPreferida(centroId, alumno, sucursalPreferidaId)
                : null;
        return inicioMembresiaService.calcular(centroId, plan, elegidas, sucursal);
    }

    /**
     * Membresia con la que se registra una asistencia hoy (ver AsistenciaService). Busca entre
     * las del alumno una que cubra la disciplina: ACTIVA y dentro de su vigencia, o PENDIENTE
     * comprada hoy con clase disponible (fechaInicioAnticipable = hoy), que en ese caso ARRANCA
     * en este momento. Si no hay ninguna, el mensaje explica por que.
     */
    @Transactional
    public Membresia resolverParaAsistencia(Alumno alumno, Disciplina disciplina) {
        return usablesHoy(alumno).stream()
                .filter(m -> cubreDisciplina(m, disciplina))
                .findFirst()
                .map(this::arrancarSiEsSuDia)
                .orElseThrow(() -> new IllegalStateException(motivoSinMembresia(alumno, disciplina)));
    }

    /** Membresias del alumno con las que HOY puede entrar (ver #esUsableHoy), mas recientes primero. */
    @Transactional(readOnly = true)
    public List<Membresia> usablesHoy(Alumno alumno) {
        return membresiaRepository.findByAlumnoIdOrderByFechaInicioDesc(alumno.getId()).stream()
                .filter(this::esUsableHoy)
                .toList();
    }

    /** ACTIVA dentro de su vigencia y con clases por usar, o PENDIENTE comprada hoy que arranca con esta asistencia. */
    public boolean esUsableHoy(Membresia m) {
        LocalDate hoy = LocalDate.now();
        if (m.getEstado() == EstadoMembresia.PENDIENTE) return hoy.equals(m.getFechaInicioAnticipable());
        return m.getEstado() == EstadoMembresia.ACTIVA
                && !m.getFechaInicio().isAfter(hoy) && (m.getFechaFin() == null || !m.getFechaFin().isBefore(hoy))
                && (m.getClasesRestantes() == null || m.getClasesRestantes() > 0);
    }

    /** Regla de inicio por disponibilidad: si sigue PENDIENTE y hoy es su fechaInicioAnticipable, arranca ya. */
    @Transactional
    public Membresia arrancarSiEsSuDia(Membresia m) {
        LocalDate hoy = LocalDate.now();
        if (m.getEstado() != EstadoMembresia.PENDIENTE || !hoy.equals(m.getFechaInicioAnticipable())) return m;
        m.setFechaInicio(hoy);
        m.setFechaFin(calcularFin(m.getPlan(), hoy));
        m.setFechaInicioAnticipable(null);
        m.setEstado(EstadoMembresia.ACTIVA);
        return membresiaRepository.save(m);
    }

    /** Por que el alumno no puede entrar (a la disciplina, si se indica): para mostrarlo tal cual en recepcion. */
    @Transactional(readOnly = true)
    public String motivoSinMembresia(Alumno alumno, Disciplina disciplina) {
        List<Membresia> todas = membresiaRepository.findByAlumnoIdOrderByFechaInicioDesc(alumno.getId());
        List<Membresia> cubren = todas.stream().filter(m -> cubreDisciplina(m, disciplina)).toList();
        String nombreDisc = disciplina != null ? " de " + disciplina.getNombre() : "";
        if (todas.isEmpty()) {
            return alumno.getNombre() + " no tiene ninguna membresía registrada";
        }
        if (cubren.isEmpty()) {
            return "La membresía de " + alumno.getNombre() + " no incluye clases" + nombreDisc;
        }
        Optional<Membresia> pendiente = cubren.stream().filter(m -> m.getEstado() == EstadoMembresia.PENDIENTE).findFirst();
        if (pendiente.isPresent()) {
            return "La membresía de " + alumno.getNombre() + " todavía no empieza: arranca el " + pendiente.get().getFechaInicio();
        }
        if (cubren.stream().anyMatch(m -> m.getEstado() == EstadoMembresia.SUSPENDIDA)) {
            return "La membresía de " + alumno.getNombre() + " está suspendida";
        }
        if (cubren.stream().anyMatch(m -> m.getEstado() == EstadoMembresia.ACTIVA && m.getClasesRestantes() != null && m.getClasesRestantes() <= 0)) {
            return alumno.getNombre() + " ya usó todas las clases de su membresía";
        }
        return alumno.getNombre() + " no tiene una membresía vigente" + nombreDisc;
    }

    /** Descuenta una clase en planes por numero de clases (null = sin limite de clases). */
    public void descontarClase(Membresia m) {
        if (m.getClasesRestantes() == null) return;
        m.setClasesRestantes(m.getClasesRestantes() - 1);
        membresiaRepository.save(m);
        if (m.getClasesRestantes() <= 0) {
            adelantarRenovacion(m);
            notificacionService.notificarAdminMembresiaAgotada(m);
        }
    }

    /** Uso su ultima clase y ya habia pagado su renovacion: empieza mañana, no hasta que venza esta. */
    private void adelantarRenovacion(Membresia agotada) {
        LocalDate manana = LocalDate.now().plusDays(1);
        for (Membresia r : membresiaRepository.findByMembresiaAnteriorIdAndEstado(agotada.getId(), EstadoMembresia.PENDIENTE)) {
            if (!r.getFechaInicio().isAfter(manana)) continue;
            r.setFechaInicio(manana);
            r.setFechaFin(calcularFin(r.getPlan(), manana));
            r.setFechaInicioAnticipable(manana); // si viene mañana temprano, arranca al pasar lista
            membresiaRepository.save(r);
        }
    }

    public boolean cubreDisciplina(Membresia m, Disciplina d) {
        if (d == null) return true;
        Set<Long> permitidas = InicioMembresiaService.disciplinasPermitidas(m.getPlan(), m.getDisciplinas());
        return permitidas == null || permitidas.contains(d.getId());
    }

    @Transactional
    public Membresia crearDesdeApartadoPlan(Usuario actor, Alumno alumno, MembresiaPlan plan, LocalDate fechaInicio,
                                            BigDecimal descuentoSolicitado, Set<Long> disciplinaIds,
                                            BigDecimal anticipo, MetodoPago metodoAnticipo, Long movimientoAnticipoId,
                                            BigDecimal montoPagoAdicional, String metodoPago, CobroCreditoDto credito,
                                            Long sucursalPreferidaId, Boolean aceptaAvisoCruce) {
        boolean aCredito = MetodoPago.CREDITO.name().equals(metodoPago);
        boolean cobraEnMostrador = aCredito ? credito.deja().signum() > 0 : montoPagoAdicional != null && montoPagoAdicional.signum() > 0;
        if (cobraEnMostrador) assertCorteAbierto(actor);
        Long centroId = tenantScope.scopeId(actor);
        if (!plan.getCentro().getId().equals(centroId) || !plan.isActivo()) {
            throw new IllegalStateException("El plan \"" + plan.getNombre() + "\" ya no esta activo; no se puede dar de alta");
        }
        assertCupoDisponible(plan);
        boolean avisoCruce = reglaMembresias.validarAlta(alumno, plan, aceptaAvisoCruce);

        LocalDate inicio = fechaInicio != null ? fechaInicio : LocalDate.now();
        BigDecimal descuento = validarDescuento(actor, descuentoSolicitado, plan);
        Membresia m = construirMembresia(centroId, alumno, plan, inicio, descuento, disciplinaIds, null);
        registrarAvisoCruce(m, avisoCruce, actor);
        aplicarReglaDeInicioSiAplica(m, centroId, fechaInicio, sucursalPreferidaId);
        m = membresiaRepository.save(m);

        pagoMembresiaService.registrarAnticipoApartado(actor, m, anticipo, metodoAnticipo, movimientoAnticipoId);
        if (aCredito) {
            BigDecimal saldo = pagoMembresiaService.calcularSaldo(m);
            cobrarACredito(actor, centroId, m, validarCredito(actor, m, alumno, saldo, credito), saldo, credito, "Membresía apartada");
        } else if (cobraEnMostrador) {
            pagoMembresiaService.registrarPagoConRecibido(actor, centroId, m, montoPagoAdicional, metodoPago);
        }
        notificacionService.notificarMembresiaNueva(m);
        notificacionService.notificarAdminMembresiaNueva(m);
        if (plan.getLimiteAlumnos() != null && membresiaRepository.countVigentesPorPlan(plan.getId()) >= plan.getLimiteAlumnos()) {
            notificacionService.notificarAdminPlanLleno(plan);
        }
        return m;
    }

    private boolean yaRenovada(Membresia m) {
        return m.getId() != null && membresiaRepository.existsByMembresiaAnteriorIdAndEstadoNot(m.getId(), EstadoMembresia.CANCELADA);
    }

    @Transactional
    public MembresiaDto renovar(Usuario actor, Long membresiaAnteriorId, MembresiaRenovarRequest request) {
        // A credito sin dejar pago no entra dinero: no hace falta corte (misma regla que el POS).
        boolean aCredito = MetodoPago.CREDITO.name().equals(request.metodoPago());
        BigDecimal deja = request.credito().deja();
        if (!aCredito || deja.signum() > 0) assertCorteAbierto(actor);
        Long centroId = tenantScope.scopeId(actor);
        Membresia anterior = buscarDelCentro(membresiaAnteriorId, centroId);
        if (anterior.getEstado() == EstadoMembresia.CANCELADA) {
            throw new IllegalStateException("No se puede renovar una membresia cancelada");
        }
        // Bloqueada: dos clics o dos cajas a la vez no la renuevan (ni cobran) dos veces.
        anterior = bloqueoFilas.bloquear(Membresia.class, anterior.getId(), "Membresia no encontrada");
        String motivo = ReglaRenovacion.motivoNoRenovable(anterior, yaRenovada(anterior), LocalDate.now());
        if (motivo != null) throw new IllegalStateException("No se puede renovar. " + motivo);
        MembresiaPlan plan = buscarPlanDelCentro(request.planId(), centroId);

        LocalDate inicio;
        if (request.fechaInicio() != null) {
            if (!tenantScope.isAdminOSuperior(actor)) {
                throw new IllegalStateException("Solo Dueno o Administrador puede fijar manualmente la fecha de inicio de una renovacion");
            }
            inicio = request.fechaInicio();
        } else {
            inicio = ReglaRenovacion.inicio(anterior, LocalDate.now());
        }
        BigDecimal descuento = validarDescuento(actor, request.descuento(), plan);

        Membresia m = construirMembresia(centroId, anterior.getAlumno(), plan, inicio, descuento, request.disciplinaIds(), anterior);
        Alumno conCredito = aCredito ? validarCredito(actor, m, anterior.getAlumno(), m.getPrecioFinal(), request.credito()) : null;
        m = membresiaRepository.save(m);

        if (aCredito) {
            cobrarACredito(actor, centroId, m, conCredito, m.getPrecioFinal(), request.credito(), "Renovación");
        } else {
            registrarPagoInicialSiAplica(actor, centroId, m, request.montoPagoInicial(), request.metodoPago());
        }
        notificacionService.notificarMembresiaRenovada(m);
        return toDto(m);
    }

    /** Mismas reglas que vender a credito en el POS, y ademas el QR debe ser del alumno de la membresia. */
    private Alumno validarCredito(Usuario actor, Membresia m, Alumno alumno, BigDecimal total, CobroCreditoDto c) {
        if (total.signum() <= 0) throw new IllegalArgumentException("No queda nada por pagar: no hay nada que dejar a crédito");
        Centro centro = m.getCentro();
        // Credito a plazo: solo se puede dar credito de los planes que el centro marco elegibles.
        if (centro != null && centro.isCreditoPlazosActivo() && !centro.planElegibleCredito(m.getPlan())) {
            throw new IllegalStateException("Este plan no está habilitado para crédito: "
                    + (m.getPlan() != null ? m.getPlan().getNombre() : m.getPlanNombreSnapshot()));
        }
        Alumno identificado = creditoService.validarVenta(actor, c.qr(), alumno.getId(), c.identificacionValidada(), total, c.deja(),
                CreditoService.TipoCredito.MEMBRESIA);
        if (!identificado.getId().equals(alumno.getId())) {
            throw new IllegalArgumentException("Ese QR es de " + identificado.getNombre() + ", y la membresía es de " + alumno.getNombre());
        }
        return identificado;
    }

    /** Lo que no paga queda en su cuenta; lo que deja es un pago normal de la membresia (entra al corte). */
    private void cobrarACredito(Usuario actor, Long centroId, Membresia m, Alumno alumno, BigDecimal total, CobroCreditoDto c,
                                String motivo) {
        BigDecimal deja = c.deja();
        BigDecimal queda = total.subtract(deja);
        if (queda.signum() > 0) {
            pagoMembresiaService.registrarACredito(actor, m, alumno, queda, c.sinQr(), motivo);
        }
        if (deja.signum() <= 0) return;
        MetodoPago metodo = CreditoService.metodoAbono(c.metodoAbono() != null ? c.metodoAbono() : "");
        BigDecimal recibido = deja;
        if (metodo == MetodoPago.EFECTIVO) {
            recibido = c.recibido();
            if (recibido == null || recibido.compareTo(deja) < 0) {
                throw new IllegalArgumentException("Lo que entrega en efectivo debe cubrir el pago que deja");
            }
        }
        pagoMembresiaService.registrarPagoConRecibido(actor, centroId, m, recibido, metodo.name());
    }

    @Transactional
    public MembresiaDto suspender(Usuario actor, Long id, String motivo) {
        if (!com.nexora.sport.security.PermisoEvaluator.tiene(actor, com.nexora.sport.model.Permiso.MEMBRESIAS_SUSPENDER)) {
            throw new IllegalStateException("No tienes permiso para suspender membresias");
        }
        Membresia m = buscarDelCentro(id, tenantScope.scopeId(actor));
        if (m.getEstado() == EstadoMembresia.CANCELADA || m.getEstado() == EstadoMembresia.VENCIDA) {
            throw new IllegalStateException("No se puede suspender una membresia " + m.getEstado().name().toLowerCase());
        }
        m.setEstado(EstadoMembresia.SUSPENDIDA);
        m.setSuspendidaMotivo(motivo);
        m.setSuspendidaEn(LocalDateTime.now());
        m.setSuspendidaPor(actor);
        return toDto(membresiaRepository.save(m));
    }

    @Transactional
    public MembresiaDto reanudar(Usuario actor, Long id) {
        if (!tenantScope.isAdminOSuperior(actor)) {
            throw new IllegalStateException("Solo Dueno o Administrador puede reanudar una membresia");
        }
        Membresia m = buscarDelCentro(id, tenantScope.scopeId(actor));
        if (m.getEstado() != EstadoMembresia.SUSPENDIDA) {
            throw new IllegalStateException("Esta membresia no esta suspendida");
        }
        LocalDate hoy = LocalDate.now();
        if (m.getFechaFin() != null && m.getFechaFin().isBefore(hoy)) {
            m.setEstado(EstadoMembresia.VENCIDA);
        } else if (m.getFechaInicio().isAfter(hoy)) {
            m.setEstado(EstadoMembresia.PENDIENTE);
        } else {
            m.setEstado(EstadoMembresia.ACTIVA);
        }
        return toDto(membresiaRepository.save(m));
    }

    @Transactional
    public MembresiaDto cancelar(Usuario actor, Long id, String motivo) {
        if (!com.nexora.sport.security.PermisoEvaluator.tiene(actor, com.nexora.sport.model.Permiso.MEMBRESIAS_CANCELAR)) {
            throw new IllegalStateException("No tienes permiso para cancelar membresias");
        }
        Membresia m = buscarDelCentro(id, tenantScope.scopeId(actor));
        if (m.getEstado() == EstadoMembresia.CANCELADA) {
            throw new IllegalStateException("Esta membresia ya esta cancelada");
        }
        m.setEstado(EstadoMembresia.CANCELADA);
        m.setCanceladaMotivo(motivo);
        m.setCanceladaEn(LocalDateTime.now());
        m.setCanceladaPor(actor);
        m = membresiaRepository.save(m);
        notificacionService.notificarAdminMembresiaCanceladaOVencida(m, "fue cancelada");
        return toDto(m);
    }

    public Membresia buscar(Long id) {
        return membresiaRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Membresia no encontrada"));
    }

    /** Ticket ESC/POS (hex) de la membresia, para la impresora termica via QZ Tray. */
    @Transactional(readOnly = true)
    public String ticketEscPos(Usuario actor, Long id) {
        Membresia m = buscarDelCentro(id, tenantScope.scopeId(actor));
        List<PagoMembresia> pagos = pagoMembresiaRepository.findByMembresiaIdOrderByFechaDescCreatedAtDesc(m.getId()).stream()
                .filter(p -> p.getEstado() == EstadoPago.VALIDO)
                .toList();
        return escPosTicketService.buildMembresia(m, pagos, pagoMembresiaService.calcularSaldo(m));
    }

    private Membresia buscarDelCentro(Long id, Long centroId) {
        Membresia m = buscar(id);
        if (!m.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Membresia no encontrada");
        }
        return m;
    }

    /** Registrar/renovar una membresia puede cobrar de inmediato (montoPagoInicial), asi
     * que exige un corte de caja propio abierto igual que VentaService#crear -- sin
     * excepcion para Dueno/SUPER_ADMIN, mismo criterio que ya aplica al vender en el POS. */
    private void assertCorteAbierto(Usuario actor) {
        corteCajaRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO)
                .orElseThrow(() -> new IllegalStateException("Debes abrir un corte de caja antes de registrar una membresia"));
    }

    private MembresiaPlan buscarPlanDelCentro(Long planId, Long centroId) {
        MembresiaPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Plan no encontrado"));
        if (!plan.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Plan no encontrado");
        }
        if (!plan.isActivo()) {
            throw new IllegalStateException("Este plan esta desactivado");
        }
        return plan;
    }

    /** Solo aplica a contrataciones NUEVAS (crear): una renovacion es del mismo alumno
     * que ya ocupaba el cupo, no le suma un lugar nuevo al plan. */
    private void assertCupoDisponible(MembresiaPlan plan) {
        if (plan.getLimiteAlumnos() == null) return;
        long ocupados = membresiaRepository.countVigentesPorPlan(plan.getId());
        if (ocupados >= plan.getLimiteAlumnos()) {
            throw new IllegalStateException("Este plan ya alcanzo su cupo maximo de alumnos");
        }
    }

    private Alumno buscarAlumnoDelCentro(Long alumnoId, Long centroId) {
        Alumno alumno = alumnoRepository.findById(alumnoId)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        if (!alumno.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Alumno no encontrado");
        }
        return alumno;
    }

    /** Permiso DESCUENTOS_APLICAR y topes del plan (ver TopeDescuento). */
    private BigDecimal validarDescuento(Usuario actor, BigDecimal descuento, MembresiaPlan plan) {
        BigDecimal d = descuento != null ? descuento : BigDecimal.ZERO;
        TopeDescuento.validarAplicacion(actor, plan.getNombre(), d, plan.getPrecio(), 1,
                plan.getDescuentoMaximoMonto(), plan.getDescuentoMaximoPorcentaje());
        return d;
    }

    private Membresia construirMembresia(Long centroId, Alumno alumno, MembresiaPlan plan, LocalDate inicio,
                                          BigDecimal descuento, Set<Long> disciplinaIds, Membresia anterior) {
        Membresia m = new Membresia();
        m.setCentro(centroRepository.getReferenceById(centroId));
        m.setAlumno(alumno);
        m.setPlan(plan);
        m.setPlanNombreSnapshot(plan.getNombre());
        m.setTipoPlanSnapshot(plan.getTipoPlan());
        m.setFechaInicio(inicio);
        m.setFechaFin(calcularFin(plan, inicio));
        m.setNumeroClasesContratadas(plan.getNumeroClasesIncluidas());
        m.setClasesRestantes(plan.getNumeroClasesIncluidas());
        BigDecimal precioBase = aplicarCongelacion(m, plan, inicio, anterior);
        m.setPrecioOriginal(precioBase);
        m.setDescuento(descuento);
        m.setPrecioFinal(precioBase.subtract(descuento));
        m.setEstado(inicio.isAfter(LocalDate.now()) ? EstadoMembresia.PENDIENTE : EstadoMembresia.ACTIVA);
        m.setMembresiaAnterior(anterior);
        validarYAplicarDisciplinas(m, plan, disciplinaIds);
        return m;
    }

    /**
     * Price lock. Devuelve el precio base a cobrar y, cuando aplica, graba el candado en la membresia:
     * - Renovacion con candado vigente del MISMO plan: cobra el precio congelado y hereda el candado.
     * - Alta nueva de un plan congelable: graba un candado por {@code congelacionMeses} desde el inicio.
     * - En cualquier otro caso (candado vencido, cambio de plan, plan no congelable): precio actual del plan.
     */
    private BigDecimal aplicarCongelacion(Membresia m, MembresiaPlan plan, LocalDate inicio, Membresia anterior) {
        boolean candadoVigente = anterior != null
                && anterior.getPrecioCongelado() != null && anterior.getCongeladoHasta() != null
                && !inicio.isAfter(anterior.getCongeladoHasta())
                && anterior.getPlan() != null && anterior.getPlan().getId().equals(plan.getId());
        if (candadoVigente) {
            m.setPrecioCongelado(anterior.getPrecioCongelado());
            m.setCongeladoHasta(anterior.getCongeladoHasta());
            return anterior.getPrecioCongelado();
        }
        if (anterior == null && plan.isPrecioCongelable()) {
            int meses = plan.getCongelacionMeses() != null ? plan.getCongelacionMeses() : 12;
            m.setPrecioCongelado(plan.getPrecio());
            m.setCongeladoHasta(inicio.plusMonths(meses));
        }
        return plan.getPrecio();
    }

    /** La promo solo se contrata (altas nuevas) dentro de su ventana; las renovaciones no se revisan. */
    private void validarPlanContratable(MembresiaPlan plan) {
        LocalDate hoy = LocalDate.now();
        if (plan.getDisponibleDesde() != null && hoy.isBefore(plan.getDisponibleDesde())) {
            throw new IllegalArgumentException("El plan \"" + plan.getNombre() + "\" se puede contratar a partir del "
                    + plan.getDisponibleDesde());
        }
        if (plan.getDisponibleHasta() != null && hoy.isAfter(plan.getDisponibleHasta())) {
            throw new IllegalArgumentException("La promoción del plan \"" + plan.getNombre() + "\" terminó el "
                    + plan.getDisponibleHasta());
        }
    }

    private void validarYAplicarDisciplinas(Membresia m, MembresiaPlan plan, Set<Long> disciplinaIds) {
        if (plan.isAccesoCompleto()) {
            m.setDisciplinas(new HashSet<>());
            return;
        }
        Set<Disciplina> permitidas = plan.getDisciplinas();
        if (permitidas.isEmpty()) {
            if (disciplinaIds != null && !disciplinaIds.isEmpty()) {
                throw new IllegalArgumentException("Este plan no tiene disciplinas configuradas");
            }
            m.setDisciplinas(new HashSet<>());
            return;
        }
        if (disciplinaIds == null || disciplinaIds.isEmpty()) {
            throw new IllegalArgumentException("Selecciona al menos una disciplina permitida por este plan");
        }
        int max = plan.getMaxDisciplinasSeleccionables() != null ? plan.getMaxDisciplinasSeleccionables() : 1;
        if (disciplinaIds.size() > max) {
            throw new IllegalArgumentException("Este plan permite elegir hasta " + max + " disciplina(s)");
        }
        Set<Long> permitidasIds = permitidas.stream().map(Disciplina::getId).collect(Collectors.toSet());
        if (!permitidasIds.containsAll(disciplinaIds)) {
            throw new IllegalArgumentException("Seleccionaste una disciplina no permitida por este plan");
        }
        m.setDisciplinas(permitidas.stream().filter(d -> disciplinaIds.contains(d.getId())).collect(Collectors.toSet()));
    }

    private void registrarPagoInicialSiAplica(Usuario actor, Long centroId, Membresia m, BigDecimal montoPagoInicial, String metodoPago) {
        if (montoPagoInicial != null && montoPagoInicial.compareTo(BigDecimal.ZERO) > 0) {
            pagoMembresiaService.registrarPagoConRecibido(actor, centroId, m, montoPagoInicial, metodoPago);
        }
    }

    private LocalDate calcularFin(MembresiaPlan plan, LocalDate inicio) {
        Integer cantidad = plan.getDuracionCantidad();
        UnidadDuracion unidad = plan.getDuracionUnidad();
        if (cantidad == null || unidad == null) {
            return null; // POR_CLASES/PASE sin vigencia configurada: solo se agota por clases.
        }
        return switch (unidad) {
            case DIA -> inicio.plusDays(cantidad);
            case SEMANA -> inicio.plusWeeks(cantidad);
            case MES -> inicio.plusMonths(cantidad);
            case ANIO -> inicio.plusYears(cantidad);
        };
    }

    @Transactional(readOnly = true)
    public List<MembresiaDto> proximasAVencer(Usuario actor, int diasHorizonte) {
        Long centroId = tenantScope.scopeId(actor);
        return membresiaRepository.findProximasAVencer(centroId, LocalDate.now(), LocalDate.now().plusDays(diasHorizonte))
                .stream().map(this::toDto).toList();
    }

    /** Marca como VENCIDA cualquier membresia activa cuya fecha_fin ya paso. Se corre al vuelo y via job diario. */
    @Transactional
    public void actualizarVencidas(Long centroId) {
        var vencidas = centroId != null
                ? membresiaRepository.findVencidasNoActualizadas(centroId, LocalDate.now())
                : membresiaRepository.findAllVencidasNoActualizadas(LocalDate.now());
        vencidas.forEach(m -> m.setEstado(EstadoMembresia.VENCIDA));
        membresiaRepository.saveAll(vencidas);
    }

    /** Activa cualquier membresia PENDIENTE cuya fecha_inicio ya llego (renovacion anticipada que ya arranco). */
    @Transactional
    public void activarPendientes(Long centroId) {
        var pendientes = centroId != null
                ? membresiaRepository.findPendientesParaActivar(centroId, LocalDate.now())
                : membresiaRepository.findAllPendientesParaActivar(LocalDate.now());
        pendientes.forEach(m -> m.setEstado(EstadoMembresia.ACTIVA));
        membresiaRepository.saveAll(pendientes);
    }

    public MembresiaDto toDto(Membresia m) {
        BigDecimal totalPagado = pagoMembresiaRepository.sumValidoByMembresiaId(m.getId());
        BigDecimal saldo = m.getPrecioFinal().subtract(totalPagado);
        Long diasParaVencer = m.getFechaFin() != null ? ChronoUnit.DAYS.between(LocalDate.now(), m.getFechaFin()) : null;
        boolean renovada = yaRenovada(m);

        List<String> indicadores = new ArrayList<>();
        boolean vigenteOPendiente = m.getEstado() == EstadoMembresia.ACTIVA || m.getEstado() == EstadoMembresia.PENDIENTE;
        if (vigenteOPendiente && diasParaVencer != null && diasParaVencer >= 0 && diasParaVencer <= UMBRAL_DIAS_PROXIMA_A_VENCER) {
            indicadores.add("PROXIMA_A_VENCER");
        }
        if (saldo.signum() > 0) {
            indicadores.add("SALDO_PENDIENTE");
            if (m.getEstado() == EstadoMembresia.VENCIDA) indicadores.add("PAGO_VENCIDO");
        }
        if (m.getClasesRestantes() != null) {
            if (m.getClasesRestantes() <= 0) indicadores.add("AGOTADA");
            else if (m.getClasesRestantes() <= UMBRAL_CLASES_POR_AGOTARSE) indicadores.add("CLASES_POR_AGOTARSE");
        }

        return new MembresiaDto(
                m.getId(), m.getAlumno().getId(), m.getAlumno().getNombre(), m.getAlumno().isCreditoAutorizado(), m.getPlan().getId(),
                m.getPlanNombreSnapshot(), m.getTipoPlanSnapshot().name(),
                m.getDisciplinas().stream().map(Disciplina::getId).collect(Collectors.toSet()),
                m.getDisciplinas().stream().map(Disciplina::getNombre).collect(Collectors.toSet()),
                m.getFechaInicio(), m.getFechaFin(), m.getNumeroClasesContratadas(), m.getClasesRestantes(),
                m.getPrecioOriginal(), m.getDescuento(), m.getPrecioFinal(),
                m.getPrecioCongelado(), m.getCongeladoHasta(), totalPagado, saldo,
                m.getEstado().name(), diasParaVencer, indicadores,
                m.getMembresiaAnterior() != null ? m.getMembresiaAnterior().getId() : null, renovada,
                m.getSuspendidaMotivo(), m.getCanceladaMotivo(), m.getFechaInicioAnticipable(),
                ReglaRenovacion.motivoNoRenovable(m, renovada, LocalDate.now())
        );
    }
}
