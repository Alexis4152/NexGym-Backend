package com.nexora.sport.service;

import com.nexora.sport.dto.AsistenciaDto;
import com.nexora.sport.dto.AsistenciaRequest;
import com.nexora.sport.dto.KioscoDtos.EscaneoRequest;
import com.nexora.sport.dto.KioscoDtos.EventoDto;
import com.nexora.sport.dto.KioscoDtos.OpcionDto;
import com.nexora.sport.dto.KioscoDtos.ResultadoDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto.MembresiaOpcion;
import com.nexora.sport.dto.OpcionesAsistenciaDto.Opcion;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Modo kiosco: el alumno escanea su QR en la pantalla de la entrada y el sistema decide con
 * las MISMAS reglas que recepcion (AsistenciaService#opciones / #registrar), acotado a la
 * sucursal del dispositivo:
 * <ul>
 *   <li>una sola opcion disponible: la registra;</li>
 *   <li>varias (clases, acceso libre o membresias): el alumno elige en la pantalla;</li>
 *   <li>una clase que no es su horario y con lugar: entra solo por hoy y se le pide pasar a
 *       recepcion a decir si cambia de horario (y a recepcion le llega el aviso);</li>
 *   <li>si no puede entrar: el motivo, escrito para el alumno (sin montos), y aviso a recepcion.</li>
 * </ul>
 * Cada escaneo deja un EventoAcceso que recepcion ve en vivo.
 *
 * El escaneo no corre en una sola transaccion: si el registro falla (p. ej. alguien tomo el
 * ultimo lugar un instante antes) se revierte solo el registro y el aviso se guarda igual.
 */
@Service
public class KioscoService {

    private static final Logger log = LoggerFactory.getLogger(KioscoService.class);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("H:mm");
    static final String PASA_A_RECEPCION = "Pasa a recepción, por favor.";

    // Nivel = color de la pantalla para el alumno (verde / amarillo / rojo), independiente del tipo.
    static final String NIVEL_EXITO = "EXITO";
    static final String NIVEL_ADVERTENCIA = "ADVERTENCIA";
    static final String NIVEL_ERROR = "ERROR";

    private final DispositivoAccesoService dispositivoService;
    private final AsistenciaService asistenciaService;
    private final AlumnoRepository alumnoRepository;
    private final MembresiaRepository membresiaRepository;
    private final MembresiaService membresiaService;
    private final ClaseRepository claseRepository;
    private final AsistenciaRepository asistenciaRepository;
    private final InscripcionClaseRepository inscripcionRepository;
    private final EventoAccesoRepository eventoRepository;
    private final DispositivoAccesoRepository dispositivoRepository;
    private final CentroRepository centroRepository;
    private final SucursalRepository sucursalRepository;
    private final CreditoService creditoService;
    private final TenantScope tenantScope;
    private final TransactionTemplate tx;

    public KioscoService(DispositivoAccesoService dispositivoService, AsistenciaService asistenciaService,
                         AlumnoRepository alumnoRepository, MembresiaRepository membresiaRepository,
                         MembresiaService membresiaService, ClaseRepository claseRepository,
                         AsistenciaRepository asistenciaRepository, InscripcionClaseRepository inscripcionRepository,
                         EventoAccesoRepository eventoRepository, DispositivoAccesoRepository dispositivoRepository,
                         CentroRepository centroRepository, SucursalRepository sucursalRepository,
                         CreditoService creditoService, TenantScope tenantScope, PlatformTransactionManager transactionManager) {
        this.dispositivoService = dispositivoService;
        this.asistenciaService = asistenciaService;
        this.alumnoRepository = alumnoRepository;
        this.membresiaRepository = membresiaRepository;
        this.membresiaService = membresiaService;
        this.claseRepository = claseRepository;
        this.asistenciaRepository = asistenciaRepository;
        this.inscripcionRepository = inscripcionRepository;
        this.eventoRepository = eventoRepository;
        this.dispositivoRepository = dispositivoRepository;
        this.centroRepository = centroRepository;
        this.sucursalRepository = sucursalRepository;
        this.creditoService = creditoService;
        this.tenantScope = tenantScope;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Lo que se decidio con el alumno, antes de registrar (para no mezclar transacciones). */
    private record Plan(DispositivoAcceso dispositivo, Long alumnoId, String nombreCompleto, String primerNombre,
                        String fotoUrl, ResultadoDto resultado, String detallePersonal,
                        Opcion registrar, Long membresiaId, String horariosFijos) {}

    // ------------------------------------------------------------ escaneo

    public ResultadoDto escanear(String token, EscaneoRequest request) {
        Plan plan = tx.execute(s -> planificar(token, request));
        if (plan.registrar() == null) {
            guardarEvento(plan, resultadoDe(plan.resultado()), null);
            return plan.resultado();
        }
        Opcion o = plan.registrar();
        AsistenciaDto asistencia;
        try {
            asistencia = asistenciaService.registrarDispositivo(plan.dispositivo(), new AsistenciaRequest(
                    plan.alumnoId(), o.accesoLibre() ? o.disciplinaId() : null, o.claseId(), plan.membresiaId(),
                    o.requiereInscripcion() ? "SOLO_HOY" : null));
        } catch (RuntimeException e) {
            // P. ej. otro alumno tomo el ultimo lugar un instante antes.
            log.info("Kiosco {}: no se pudo registrar a {}: {}", plan.dispositivo().getId(), plan.alumnoId(), e.getMessage());
            boolean seLleno = e.getMessage() != null && e.getMessage().contains("llena");
            ResultadoDto r = seLleno
                    ? advertencia(plan.fotoUrl(), "La clase se acaba de llenar",
                            "Alguien tomó el último lugar hace un momento.", "Pregunta en recepción por otro horario.")
                    : rechazo(plan.fotoUrl(), "No pudimos registrar tu entrada",
                            "Algo cambió mientras te registrábamos.", PASA_A_RECEPCION);
            guardarEvento(conDetalle(plan, r, plan.nombreCompleto() + ": no se pudo registrar (" + e.getMessage() + ")"),
                    ResultadoAcceso.RECHAZADO, null);
            return r;
        }
        boolean fueraDeHorario = o.requiereInscripcion();
        ResultadoDto r = bienvenida(plan, o, asistencia, fueraDeHorario);
        String detalle = plan.nombreCompleto() + " entró a " + descripcion(o)
                + (fueraDeHorario ? " sin tener ese horario (solo por hoy)."
                        + (plan.horariosFijos().isEmpty() ? " No tiene horario fijo." : " Sus horarios fijos: " + plan.horariosFijos() + ".")
                        + " Confirmar si es solo por hoy o cambia de horario." : ".");
        guardarEvento(conDetalle(plan, r, detalle),
                fueraDeHorario ? ResultadoAcceso.ENTRADA_FUERA_HORARIO : ResultadoAcceso.ENTRADA, asistencia.id());
        return r;
    }

    private Plan planificar(String token, EscaneoRequest request) {
        DispositivoAcceso d = dispositivoService.autenticar(token);
        d.setUltimoUso(LocalDateTime.now());
        dispositivoRepository.save(d);
        // Se inicializa lo que se usa fuera de esta transaccion.
        d.getSucursal().getNombre();
        d.getCentro().getNombre();

        Optional<Alumno> encontrado = alumnoRepository.findByCodigoQrAndDeletedAtIsNull(AlumnoService.normalizarQr(request.qr()))
                .filter(a -> a.getCentro().getId().equals(d.getCentro().getId()));
        if (encontrado.isEmpty()) {
            ResultadoDto r = rechazo(null, "No reconocimos tu código", "Revisa que sea tu código de acceso del gimnasio.", PASA_A_RECEPCION);
            return new Plan(d, null, null, null, null, r, "Se escaneó un código que no es de ningún alumno del centro.", null, null, "");
        }
        Alumno alumno = encontrado.get();
        String nombre = alumno.getNombre();
        String primer = primerNombre(nombre);
        String foto = alumno.getFotoUrl();

        if (alumno.getEstado() != EstadoAlumno.ACTIVO) {
            ResultadoDto r = rechazo(foto, "Tu cuenta está inactiva", "Hola, " + primer + ". Con gusto te ayudamos a reactivarla.", PASA_A_RECEPCION);
            return plan(d, alumno, r, nombre + " intentó entrar, pero está " + alumno.getEstado().name().toLowerCase() + ".", null, null);
        }

        OpcionesAsistenciaDto info = asistenciaService.opcionesDispositivo(d, alumno.getId());
        if (info.opciones().isEmpty()) {
            return sinOpciones(d, alumno, info.motivo());
        }

        // Pares (opcion, membresia) disponibles: lo que el alumno puede elegir.
        List<Map.Entry<Opcion, MembresiaOpcion>> disponibles = new ArrayList<>();
        for (Opcion o : info.opciones()) {
            if (o.bloqueo() != null) continue;
            for (MembresiaOpcion m : o.membresias()) disponibles.add(Map.entry(o, m));
        }

        if (request.claseId() != null || request.disciplinaId() != null) {
            Optional<Opcion> elegida = info.opciones().stream()
                    .filter(o -> request.claseId() != null ? Objects.equals(o.claseId(), request.claseId())
                            : o.accesoLibre() && Objects.equals(o.disciplinaId(), request.disciplinaId()))
                    .findFirst();
            if (elegida.isEmpty()) {
                ResultadoDto r = advertencia(foto, "Esa opción ya no está disponible", "Vuelve a escanear tu código, por favor.", null);
                return plan(d, alumno, r, nombre + " eligió una opción que ya no estaba disponible.", null, null);
            }
            Opcion o = elegida.get();
            if (o.bloqueo() != null) return bloqueado(d, alumno, o);
            MembresiaOpcion m = o.membresias().stream()
                    .filter(x -> request.membresiaId() == null || x.membresiaId().equals(request.membresiaId()))
                    .findFirst().orElse(o.membresias().get(0));
            return planRegistro(d, alumno, o, m);
        }

        if (disponibles.isEmpty()) {
            return bloqueado(d, alumno, info.opciones().get(0));
        }
        if (disponibles.size() == 1) {
            return planRegistro(d, alumno, disponibles.get(0).getKey(), disponibles.get(0).getValue());
        }
        List<OpcionDto> opciones = disponibles.stream().map(e -> opcionDto(e.getKey(), e.getValue(), disponibles)).toList();
        ResultadoDto r = new ResultadoDto("ELEGIR", "ELEGIR", "¡Hola, " + primer + "!", "¿A qué vienes hoy?", "Toca una opción.",
                foto, opciones, false);
        return plan(d, alumno, r, null, null, null);
    }

    private Plan planRegistro(DispositivoAcceso d, Alumno alumno, Opcion o, MembresiaOpcion m) {
        String horarios = o.requiereInscripcion() ? horariosFijos(alumno) : "";
        return new Plan(d, alumno.getId(), alumno.getNombre(), primerNombre(alumno.getNombre()), alumno.getFotoUrl(),
                null, null, o, m.membresiaId(), horarios);
    }

    /** Sin nada a que entrar ahora: o no tiene membresia que sirva hoy, o no hay clase en horario. */
    private Plan sinOpciones(DispositivoAcceso d, Alumno alumno, String motivoPersonal) {
        String primer = primerNombre(alumno.getNombre());
        List<Membresia> usables = membresiaService.usablesHoy(alumno);
        if (usables.isEmpty()) {
            ResultadoDto r = rechazo(alumno.getFotoUrl(), motivoMembresia(alumno), "Hola, " + primer + ".",
                    "Pasa a recepción para renovarla.");
            return plan(d, alumno, r, motivoPersonal, null, null);
        }
        String proxima = proximaClase(d, usables);
        ResultadoDto r = advertencia(alumno.getFotoUrl(), "Aún no es hora de tu clase",
                proxima != null ? "Tu próxima clase hoy es " + proxima + "." : "Hoy ya no tienes clases en esta sucursal.",
                proxima != null ? "Puedes entrar desde " + AsistenciaService.MINUTOS_ANTES_DE_CLASE + " minutos antes." : null);
        return plan(d, alumno, r, motivoPersonal, null, null);
    }

    /** La opcion existe pero no se puede: ya entro, la clase esta llena o debe dinero. */
    private Plan bloqueado(DispositivoAcceso d, Alumno alumno, Opcion o) {
        String foto = alumno.getFotoUrl();
        String primer = primerNombre(alumno.getNombre());
        if (o.yaRegistrada()) {
            String hora = horaDeEntrada(alumno, o);
            ResultadoDto r = new ResultadoDto(ResultadoAcceso.YA_REGISTRADO.name(), NIVEL_ADVERTENCIA, "Ya registraste tu entrada",
                    "Hola, " + primer + ". Entraste a " + o.disciplinaNombre() + (hora != null ? " a las " + hora : "") + ". ¡Disfruta tu clase!",
                    null, foto, List.of(), true);
            return plan(d, alumno, r, alumno.getNombre() + " volvió a escanear: ya tenía registrada su entrada a "
                    + descripcion(o) + ".", null, null);
        }
        boolean llena = !o.accesoLibre() && !o.horarioFijo() && !o.reservada()
                && o.lugaresDisponibles() != null && o.lugaresDisponibles() <= 0;
        if (llena) {
            ResultadoDto r = advertencia(foto, "Clase llena",
                    o.disciplinaNombre() + " de las " + hora(o.horaInicio()) + " ya no tiene lugares.",
                    "Solo pueden entrar quienes tienen ese horario o reserva. " + PASA_A_RECEPCION);
            return plan(d, alumno, r, alumno.getNombre() + " no pudo entrar a " + descripcion(o) + ": " + o.bloqueo(), null, null);
        }
        boolean adeudo = o.bloqueo() != null && o.bloqueo().toLowerCase(Locale.ROOT).contains("saldo");
        ResultadoDto r = adeudo
                ? advertencia(foto, "Tienes un pago pendiente", "Hola, " + primer + ". En recepción lo resolvemos rápido.", PASA_A_RECEPCION)
                : rechazo(foto, "No pudimos registrar tu entrada", "Hola, " + primer + ".", PASA_A_RECEPCION);
        return plan(d, alumno, r, alumno.getNombre() + " no pudo entrar a " + descripcion(o) + ": " + o.bloqueo(), null, null);
    }

    // ------------------------------------------------------------ mensajes

    private ResultadoDto bienvenida(Plan plan, Opcion o, AsistenciaDto a, boolean fueraDeHorario) {
        String mensaje = o.accesoLibre()
                ? "Te damos la bienvenida. ¡Buen entrenamiento!"
                : "Te damos la bienvenida a " + o.disciplinaNombre() + " · " + hora(o.horaInicio()) + " a " + hora(o.horaFin());
        String indicacion;
        if (fueraDeHorario) {
            indicacion = "Esta no es tu clase habitual: pasa a recepción para indicar si es solo por hoy o si cambias a este horario.";
        } else if (a.clasesRestantes() != null) {
            indicacion = a.clasesRestantes() == 0 ? "Esta fue la última clase de tu membresía."
                    : "Te " + (a.clasesRestantes() == 1 ? "queda 1 clase" : "quedan " + a.clasesRestantes() + " clases") + " en tu membresía.";
        } else {
            indicacion = null;
        }
        // Credito a plazo vencido: aviso NO bloqueante (el acceso ya se registro), pasa a administracion.
        if (creditoService.tieneAvisoCreditoVencido(plan.alumnoId())) {
            String aviso = "Tienes un crédito vencido: pasa con el administrador para revisar tu situación.";
            indicacion = indicacion == null ? aviso : indicacion + " " + aviso;
        }
        return new ResultadoDto(fueraDeHorario ? ResultadoAcceso.ENTRADA_FUERA_HORARIO.name() : ResultadoAcceso.ENTRADA.name(),
                fueraDeHorario ? NIVEL_ADVERTENCIA : NIVEL_EXITO,
                "¡Hola, " + plan.primerNombre() + "!", mensaje, indicacion, plan.fotoUrl(), List.of(), true);
    }

    /** Rechazo en ROJO: error real o cuenta/membresia que no permite entrar (vencida, suspendida,
     * cancelada, inactiva, QR desconocido). */
    private static ResultadoDto rechazo(String foto, String titulo, String mensaje, String indicacion) {
        return rechazo(foto, titulo, mensaje, indicacion, NIVEL_ERROR);
    }

    /** Aviso en AMARILLO: no entra ahora, pero no es un problema de su cuenta (clase llena, sin
     * clase a esta hora, opcion que ya no esta, pago pendiente que recepcion puede resolver). */
    private static ResultadoDto advertencia(String foto, String titulo, String mensaje, String indicacion) {
        return rechazo(foto, titulo, mensaje, indicacion, NIVEL_ADVERTENCIA);
    }

    private static ResultadoDto rechazo(String foto, String titulo, String mensaje, String indicacion, String nivel) {
        return new ResultadoDto(ResultadoAcceso.RECHAZADO.name(), nivel, titulo, mensaje, indicacion, foto, List.of(), false);
    }

    /** El motivo de no tener membresia, dicho al alumno (misma logica que MembresiaService#motivoSinMembresia). */
    String motivoMembresia(Alumno alumno) {
        List<Membresia> todas = membresiaRepository.findByAlumnoIdOrderByFechaInicioDesc(alumno.getId());
        if (todas.isEmpty()) return "No tienes una membresía";
        Optional<Membresia> pendiente = todas.stream().filter(m -> m.getEstado() == EstadoMembresia.PENDIENTE).findFirst();
        if (pendiente.isPresent() && pendiente.get().getFechaInicio() != null) {
            return "Tu membresía empieza el " + pendiente.get().getFechaInicio().format(FECHA);
        }
        if (todas.stream().anyMatch(m -> m.getEstado() == EstadoMembresia.SUSPENDIDA)) return "Tu membresía está suspendida";
        if (todas.stream().anyMatch(m -> m.getEstado() == EstadoMembresia.ACTIVA
                && m.getClasesRestantes() != null && m.getClasesRestantes() <= 0)) {
            return "Ya usaste todas las clases de tu membresía";
        }
        LocalDate hoy = LocalDate.now();
        Optional<LocalDate> vencio = todas.stream().map(Membresia::getFechaFin)
                .filter(f -> f != null && f.isBefore(hoy)).max(Comparator.naturalOrder());
        return vencio.map(f -> "Tu membresía venció el " + f.format(FECHA)).orElse("No tienes una membresía vigente");
    }

    /** Siguiente clase de hoy en la sucursal del dispositivo que cubra alguna de sus membresias. */
    private String proximaClase(DispositivoAcceso d, List<Membresia> usables) {
        LocalTime ahora = LocalTime.now();
        DiaSemana hoy = CupoClaseService.diaDe(LocalDate.now());
        return claseRepository.findByCentroIdAndActivoTrue(d.getCentro().getId()).stream()
                .filter(c -> c.getDiaSemana() == hoy && c.getDisciplina().isActivo()
                        && c.getSucursal().getId().equals(d.getSucursal().getId())
                        && c.getHoraInicio().isAfter(ahora)
                        && usables.stream().anyMatch(m -> membresiaService.cubreDisciplina(m, c.getDisciplina())))
                .min(Comparator.comparing(Clase::getHoraInicio))
                .map(c -> c.getDisciplina().getNombre() + " a las " + hora(c.getHoraInicio()))
                .orElse(null);
    }

    private String horaDeEntrada(Alumno alumno, Opcion o) {
        return asistenciaRepository.findByAlumnoIdAndFecha(alumno.getId(), LocalDate.now()).stream()
                .filter(a -> o.claseId() != null
                        ? a.getClase() != null && a.getClase().getId().equals(o.claseId())
                        : a.getClase() == null && a.getDisciplina() != null && a.getDisciplina().getId().equals(o.disciplinaId()))
                .findFirst().map(a -> hora(a.getHora())).orElse(null);
    }

    private String horariosFijos(Alumno alumno) {
        return inscripcionRepository.findByAlumnoIdAndActivaTrue(alumno.getId()).stream()
                .map(i -> i.getClase().getDisciplina().getNombre() + " " + i.getClase().getDiaSemana().name().toLowerCase()
                        + " " + hora(i.getClase().getHoraInicio()))
                .collect(Collectors.joining(", "));
    }

    private static OpcionDto opcionDto(Opcion o, MembresiaOpcion m, List<Map.Entry<Opcion, MembresiaOpcion>> todas) {
        String detalle = o.accesoLibre() ? "Acceso libre"
                : hora(o.horaInicio()) + " a " + hora(o.horaFin())
                + (o.instructorNombre() != null ? " · " + o.instructorNombre() : "")
                + (o.horarioFijo() ? " · Tu horario" : o.reservada() ? " · Tu reserva" : "");
        // Solo se muestra la membresia si hay que distinguir entre varias.
        boolean variasMembresias = todas.stream().map(e -> e.getValue().membresiaId()).distinct().count() > 1;
        String membresia = variasMembresias
                ? m.planNombre() + (m.clasesRestantes() != null ? " · quedan " + m.clasesRestantes() : "")
                : null;
        return new OpcionDto(o.claseId(), o.disciplinaId(), m.membresiaId(), o.disciplinaNombre(), detalle, membresia);
    }

    private static String descripcion(Opcion o) {
        return o.accesoLibre() ? o.disciplinaNombre() + " (acceso libre)" : o.disciplinaNombre() + " de las " + hora(o.horaInicio());
    }

    static String primerNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) return "";
        return nombre.trim().split("\\s+")[0];
    }

    private static String hora(LocalTime t) {
        return t == null ? "" : t.format(HORA);
    }

    // ------------------------------------------------------------ eventos (avisos a recepcion)

    private Plan plan(DispositivoAcceso d, Alumno alumno, ResultadoDto r, String detalle, Opcion registrar, Long membresiaId) {
        return new Plan(d, alumno.getId(), alumno.getNombre(), primerNombre(alumno.getNombre()), alumno.getFotoUrl(),
                r, detalle, registrar, membresiaId, "");
    }

    private static Plan conDetalle(Plan p, ResultadoDto r, String detalle) {
        return new Plan(p.dispositivo(), p.alumnoId(), p.nombreCompleto(), p.primerNombre(), p.fotoUrl(), r, detalle,
                p.registrar(), p.membresiaId(), p.horariosFijos());
    }

    private static ResultadoAcceso resultadoDe(ResultadoDto r) {
        return "ELEGIR".equals(r.tipo()) ? null : ResultadoAcceso.valueOf(r.tipo());
    }

    /** Guarda el aviso (no se guarda nada mientras el alumno esta eligiendo). */
    private void guardarEvento(Plan plan, ResultadoAcceso resultado, Long asistenciaId) {
        if (resultado == null) return;
        tx.executeWithoutResult(s -> {
            DispositivoAcceso d = plan.dispositivo();
            EventoAcceso e = new EventoAcceso();
            e.setCentro(centroRepository.getReferenceById(d.getCentro().getId()));
            e.setSucursal(sucursalRepository.getReferenceById(d.getSucursal().getId()));
            e.setDispositivo(dispositivoRepository.getReferenceById(d.getId()));
            if (plan.alumnoId() != null) e.setAlumno(alumnoRepository.getReferenceById(plan.alumnoId()));
            if (asistenciaId != null) e.setAsistencia(asistenciaRepository.getReferenceById(asistenciaId));
            e.setResultado(resultado);
            ResultadoDto r = plan.resultado();
            e.setMensajeAlumno(truncar(r.titulo() + ". " + r.mensaje(), 200));
            e.setDetallePersonal(truncar(plan.detallePersonal() != null ? plan.detallePersonal() : r.mensaje(), 400));
            e.setRequiereAtencion(resultado.requiereAtencion());
            eventoRepository.save(e);
        });
    }

    private static String truncar(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /** Avisos de hoy posteriores a `desdeId` en las sucursales del usuario (los mas nuevos primero, max 50). */
    @Transactional(readOnly = true)
    public List<EventoDto> eventos(Usuario actor, Long desdeId) {
        Long centroId = tenantScope.scopeId(actor);
        Set<Long> sucursales = tenantScope.sucursalesPermitidas(actor);
        boolean todas = sucursales == null;
        return eventoRepository.recientes(centroId, desdeId == null ? 0L : desdeId, LocalDate.now().atStartOfDay(),
                        todas, todas || sucursales.isEmpty() ? List.of(-1L) : sucursales, PageRequest.of(0, 50))
                .stream().map(this::toDto).toList();
    }

    @Transactional
    public EventoDto atender(Usuario actor, Long id) {
        EventoAcceso e = eventoRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Aviso no encontrado"));
        AlcanceCentro.exigir(e.getCentro(), tenantScope.scopeId(actor), "Aviso no encontrado");
        if (!tenantScope.sucursalPermite(actor, e.getSucursal().getId())) throw new ResourceNotFoundException("Aviso no encontrado");
        if (e.getAtendidoEn() == null) {
            e.setAtendidoPor(actor);
            e.setAtendidoEn(LocalDateTime.now());
            eventoRepository.save(e);
        }
        return toDto(e);
    }

    private EventoDto toDto(EventoAcceso e) {
        Alumno a = e.getAlumno();
        return new EventoDto(e.getId(), e.getFechaHora(), e.getResultado().name(),
                a != null ? a.getId() : null, a != null ? a.getNombre() : null, a != null ? a.getFotoUrl() : null,
                e.getDispositivo().getNombre(), e.getSucursal().getNombre(), e.getMensajeAlumno(), e.getDetallePersonal(),
                e.isRequiereAtencion(), e.getAtendidoEn() != null,
                e.getAtendidoPor() != null ? e.getAtendidoPor().getNombre() : null);
    }
}
