package com.nexora.sport.service;

import com.nexora.sport.dto.AsistenciaDto;
import com.nexora.sport.dto.AsistenciaRequest;
import com.nexora.sport.dto.ClaseHoyDto;
import com.nexora.sport.dto.ListaClaseDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

@Service
public class AsistenciaService {

    /** Desde cuanto antes de que empiece una clase ya se puede pasar lista a ella (y hasta que termina). */
    static final int MINUTOS_ANTES_DE_CLASE = 60;

    private final AsistenciaRepository asistenciaRepository;
    private final AlumnoRepository alumnoRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final ClaseRepository claseRepository;
    private final CentroRepository centroRepository;
    private final MembresiaRepository membresiaRepository;
    private final TenantScope tenantScope;
    private final MembresiaService membresiaService;
    private final PagoMembresiaService pagoMembresiaService;
    private final AlcanceInstructorService alcanceInstructor;
    private final ReservaRepository reservaRepository;
    private final InscripcionClaseRepository inscripcionRepository;
    private final InscripcionClaseService inscripcionService;
    private final CupoClaseService cupoClase;
    private final BloqueoFilas bloqueoFilas;
    private final AusenciaHorarioFijoRepository ausenciaRepository;
    private final CalendarioCentroService calendario;

    public AsistenciaService(AsistenciaRepository asistenciaRepository, AlumnoRepository alumnoRepository,
                              DisciplinaRepository disciplinaRepository, ClaseRepository claseRepository,
                              CentroRepository centroRepository, MembresiaRepository membresiaRepository,
                              TenantScope tenantScope, MembresiaService membresiaService,
                              PagoMembresiaService pagoMembresiaService, AlcanceInstructorService alcanceInstructor,
                              ReservaRepository reservaRepository, InscripcionClaseRepository inscripcionRepository,
                              InscripcionClaseService inscripcionService, CupoClaseService cupoClase,
                              BloqueoFilas bloqueoFilas, AusenciaHorarioFijoRepository ausenciaRepository,
                              CalendarioCentroService calendario) {
        this.ausenciaRepository = ausenciaRepository;
        this.calendario = calendario;
        this.alcanceInstructor = alcanceInstructor;
        this.reservaRepository = reservaRepository;
        this.inscripcionRepository = inscripcionRepository;
        this.inscripcionService = inscripcionService;
        this.cupoClase = cupoClase;
        this.bloqueoFilas = bloqueoFilas;
        this.asistenciaRepository = asistenciaRepository;
        this.alumnoRepository = alumnoRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.claseRepository = claseRepository;
        this.centroRepository = centroRepository;
        this.membresiaRepository = membresiaRepository;
        this.tenantScope = tenantScope;
        this.membresiaService = membresiaService;
        this.pagoMembresiaService = pagoMembresiaService;
    }

    @Transactional(readOnly = true)
    public PageResponse<AsistenciaDto> listar(Usuario actor, String q, Long disciplinaId,
                                              LocalDate desde, LocalDate hasta, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        var instructor = alcanceInstructor.instructorAcotado(actor);
        if (instructor.isPresent()) {
            var clases = alcanceInstructor.clasesActivas(instructor.get());
            if (clases.isEmpty()) return PageResponse.of(org.springframework.data.domain.Page.empty(pageable), this::toDto);
            var claseIds = clases.stream().map(Clase::getId).toList();
            var disciplinaIds = clases.stream().map(c -> c.getDisciplina().getId()).distinct().toList();
            return PageResponse.of(asistenciaRepository.buscarDeInstructor(centroId, claseIds, disciplinaIds, pageable), this::toDto);
        }
        String texto = q == null ? "" : q.trim();
        return PageResponse.of(asistenciaRepository.buscarConFiltros(centroId, texto, disciplinaId, desde, hasta, pageable), this::toDto);
    }

    public long contarHoy(Long centroId) {
        return asistenciaRepository.countByCentroIdAndFecha(centroId, LocalDate.now());
    }

    /**
     * A que puede entrar el alumno AHORA: cada clase de hoy que este en horario (desde
     * MINUTOS_ANTES_DE_CLASE antes de empezar hasta que termina) y cada disciplina de acceso
     * libre, siempre que alguna de sus membresias usables la cubra. Por cada una se proponen
     * las membresias que la pagan, la recomendada primero (ver #ordenRecomendado). Lo que ya
     * registro hoy aparece marcado para que no se repita.
     */
    @Transactional(readOnly = true)
    public OpcionesAsistenciaDto opciones(Usuario actor, Long alumnoId) {
        return opciones(actor, alumnoId, null);
    }

    /**
     * Desde donde se registra: el centro, las sucursales que abarca (null = todas), el
     * instructor acotado (solo sus clases) y quien queda como autor. En recepcion sale del
     * usuario; en un dispositivo de acceso (kiosco), de la sucursal del dispositivo.
     */
    record Alcance(Long centroId, Set<Long> sucursales, Instructor instructor, Set<Long> clasesInstructor,
                   Usuario registradoPor, DispositivoAcceso dispositivo) {}

    private Alcance alcanceDe(Usuario actor) {
        Instructor instructor = alcanceInstructor.instructorAcotado(actor).orElse(null);
        return new Alcance(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor), instructor,
                instructor != null ? alcanceInstructor.claseIds(instructor) : null, actor, null);
    }

    private static Alcance alcanceDe(DispositivoAcceso dispositivo) {
        return new Alcance(dispositivo.getCentro().getId(), Set.of(dispositivo.getSucursal().getId()),
                null, null, null, dispositivo);
    }

    /** Opciones vistas desde un dispositivo de acceso: solo clases de su sucursal (ver KioscoService). */
    @Transactional(readOnly = true)
    public OpcionesAsistenciaDto opcionesDispositivo(DispositivoAcceso dispositivo, Long alumnoId) {
        return opcionesEn(alcanceDe(dispositivo), alumnoId, null);
    }

    /** Registro desde un dispositivo de acceso: nunca crea horarios fijos (eso lo decide recepcion). */
    @Transactional
    public AsistenciaDto registrarDispositivo(DispositivoAcceso dispositivo, AsistenciaRequest request) {
        return registrarEn(alcanceDe(dispositivo), request);
    }

    /** Clases de hoy (en el alcance del actor) con su cupo y cuantos ya pasaron lista. */
    @Transactional(readOnly = true)
    public List<ClaseHoyDto> clasesHoy(Usuario actor) {
        Long centroId = tenantScope.scopeId(actor);
        boolean inhabil = !calendario.esDiaHabil(centroId, LocalDate.now());
        return clasesDeHoy(alcanceDe(actor)).stream().map(c -> claseHoyDto(c, inhabil)).toList();
    }

    /**
     * Lista de una clase de hoy para el entrenador/recepcion: sus horarios fijos (con aviso o
     * no), las reservas de hoy y cualquiera que ya paso lista ahi (p. ej. "solo por hoy").
     */
    @Transactional(readOnly = true)
    public ListaClaseDto listaClase(Usuario actor, Long claseId) {
        Long centroId = tenantScope.scopeId(actor);
        Clase c = clasesDeHoy(alcanceDe(actor)).stream().filter(x -> x.getId().equals(claseId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Esa clase no es hoy o no está en tu alcance"));
        LocalDate hoy = LocalDate.now();

        Map<Long, Asistencia> asistencias = new HashMap<>();
        asistenciaRepository.findByClaseIdAndFecha(c.getId(), hoy).forEach(a -> asistencias.put(a.getAlumno().getId(), a));
        Map<Long, ListaClaseDto.Alumno> filas = new LinkedHashMap<>();

        for (InscripcionClase i : inscripcionRepository.findByClaseIdAndActivaTrue(c.getId())) {
            if (i.getFechaInicio().isAfter(hoy)) continue;
            Alumno al = i.getAlumno();
            var aviso = ausenciaRepository.findByInscripcionIdAndFecha(i.getId(), hoy)
                    .filter(x -> x.getTipo() == TipoAusenciaHorario.AVISO);
            var dto = inscripcionService.toDto(i);
            filas.put(al.getId(), fila(al, asistencias.get(al.getId()), "HORARIO_FIJO",
                    aviso.isPresent(), aviso.map(AusenciaHorarioFijo::getMotivo).orElse(null),
                    dto.lugarApartado(), dto.faltasUltimos30Dias()));
        }
        for (Reserva r : reservaRepository.findByClaseIdAndFechaAndEstadoNot(c.getId(), hoy, EstadoReserva.CANCELADA)) {
            Alumno al = r.getAlumno();
            if (filas.containsKey(al.getId())) continue;
            Asistencia a = asistencias.get(al.getId());
            String lugar = a != null && a.isReservaCreadaAlRegistrar() ? "SOLO_HOY" : "RESERVA";
            filas.put(al.getId(), fila(al, a, lugar, false, null, true, 0));
        }
        // Quien paso lista sin estar en ninguna de las anteriores (p. ej. horario fijo creado hoy y ya cancelado).
        asistencias.forEach((alumnoId, a) -> filas.computeIfAbsent(alumnoId,
                id -> fila(a.getAlumno(), a, lugar(a) != null ? lugar(a) : "SOLO_HOY", false, null, true, 0)));

        List<ListaClaseDto.Alumno> alumnos = filas.values().stream()
                .sorted(Comparator.comparing((ListaClaseDto.Alumno f) -> ordenEstado(f.estado()))
                        .thenComparing(ListaClaseDto.Alumno::nombre, String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new ListaClaseDto(claseHoyDto(c, !calendario.esDiaHabil(centroId, hoy)), alumnos);
    }

    private ListaClaseDto.Alumno fila(Alumno al, Asistencia a, String lugar, boolean aviso, String avisoMotivo,
                                      boolean lugarApartado, long faltas) {
        String estado = a != null ? "ASISTIO" : aviso ? "AVISO" : "PENDIENTE";
        return new ListaClaseDto.Alumno(al.getId(), al.getNombre(), al.getFotoUrl(),
                a != null && lugar(a) != null && !"HORARIO_FIJO".equals(lugar(a)) ? lugar(a) : lugar,
                estado, a != null ? a.getId() : null, a != null ? a.getHora().withNano(0) : null,
                avisoMotivo, lugarApartado, faltas);
    }

    /** Pendientes primero (a quien falta pasar lista), luego los que ya llegaron, al final avisos. */
    private static int ordenEstado(String estado) {
        return switch (estado) { case "PENDIENTE" -> 0; case "ASISTIO" -> 1; default -> 2; };
    }

    private ClaseHoyDto claseHoyDto(Clase c, boolean diaInhabil) {
        LocalDate hoy = LocalDate.now();
        LocalTime ahora = LocalTime.now();
        String estado = ahora.isBefore(c.getHoraInicio()) ? "PROXIMA" : ahora.isAfter(c.getHoraFin()) ? "TERMINADA" : "EN_CURSO";
        long avisos = inscripcionRepository.findByClaseIdAndActivaTrue(c.getId()).stream()
                .filter(i -> ausenciaRepository.findByInscripcionIdAndFecha(i.getId(), hoy)
                        .filter(x -> x.getTipo() == TipoAusenciaHorario.AVISO).isPresent())
                .count();
        return new ClaseHoyDto(c.getId(), c.getDisciplina().getNombre(), c.getHoraInicio(), c.getHoraFin(),
                c.getSucursal().getNombre(), c.getInstructor() != null ? c.getInstructor().getNombre() : null,
                c.getCapacidadMaxima(), cupoClase.ocupados(c, hoy), asistenciaRepository.findByClaseIdAndFecha(c.getId(), hoy).size(),
                avisos, estado, diaInhabil);
    }

    /**
     * Igual que {@link #opciones(Usuario, Long)}, pero si viene `claseIdForzada` esa clase de
     * hoy se incluye aunque este fuera de la ventana de horario: en "Pasar lista por clase" el
     * entrenador puede marcar a alguien que llego tarde o que se le paso registrar.
     */
    @Transactional(readOnly = true)
    public OpcionesAsistenciaDto opciones(Usuario actor, Long alumnoId, Long claseIdForzada) {
        return opcionesEn(alcanceDe(actor), alumnoId, claseIdForzada);
    }

    private OpcionesAsistenciaDto opcionesEn(Alcance alcance, Long alumnoId, Long claseIdForzada) {
        Long centroId = alcance.centroId();
        Centro centro = centroRepository.findById(centroId).orElseThrow();
        Alumno alumno = alumnoEnAlcance(alcance, alumnoId);
        List<Membresia> usables = membresiaService.usablesHoy(alumno);
        if (usables.isEmpty()) {
            return sinOpciones(alumno, membresiaService.motivoSinMembresia(alumno, null));
        }

        LocalDate hoy = LocalDate.now();
        LocalTime ahora = LocalTime.now();
        boolean bloqueaAdeudo = !centro.isPermitirAccesoConAdeudo();
        Map<Long, BigDecimal> saldos = new HashMap<>();
        usables.forEach(m -> saldos.put(m.getId(), pagoMembresiaService.calcularSaldo(m)));
        List<Asistencia> deHoy = asistenciaRepository.findByAlumnoIdAndFecha(alumno.getId(), hoy);
        List<Clase> clasesHoy = clasesDeHoy(alcance);

        Map<Long, InscripcionClase> horariosFijos = new HashMap<>();
        inscripcionRepository.findByAlumnoIdAndActivaTrue(alumno.getId()).stream()
                .filter(i -> !i.getFechaInicio().isAfter(hoy))
                .forEach(i -> horariosFijos.put(i.getClase().getId(), i));

        List<OpcionesAsistenciaDto.Opcion> opciones = new ArrayList<>();
        for (Clase c : clasesHoy) {
            if (!enHorario(c, ahora) && !c.getId().equals(claseIdForzada)) continue;
            List<Membresia> pagan = quienesPagan(usables, c.getDisciplina(), saldos, bloqueaAdeudo);
            if (pagan.isEmpty()) continue;
            boolean ya = deHoy.stream().anyMatch(a -> a.getClase() != null && a.getClase().getId().equals(c.getId()));
            InscripcionClase inscripcion = horariosFijos.get(c.getId());
            boolean fijo = inscripcion != null;
            boolean reservada = !fijo && reservaActiva(c, alumno, hoy).isPresent();
            long lugares = cupoClase.disponibles(c, hoy);
            // Avisó que no venía: su lugar de hoy quedó libre; solo entra si sigue habiendo cupo.
            boolean aviso = fijo && ausenciaRepository.findByInscripcionIdAndFecha(inscripcion.getId(), hoy)
                    .filter(x -> x.getTipo() == TipoAusenciaHorario.AVISO).isPresent();
            OpcionesAsistenciaDto.Opcion o = opcionClase(c, pagan, saldos, ya, bloqueaAdeudo, fijo, reservada, lugares);
            if (aviso && o.bloqueo() == null && lugares <= 0) {
                o = conBloqueo(o, "Avisó que hoy no venía y su lugar ya se ocupó: la clase está llena");
            }
            opciones.add(o);
        }
        // Primero sus horarios fijos y reservas, luego el resto por hora.
        opciones.sort(Comparator.comparing((OpcionesAsistenciaDto.Opcion o) -> !(o.horarioFijo() || o.reservada())));
        // El acceso libre no tiene clase ni instructor: un instructor acotado solo pasa lista a sus clases.
        if (alcance.instructor() == null) {
            // Disciplinas con una clase EN CURSO ahora: su area esta ocupada, se cierra su acceso libre.
            java.util.Set<Long> disciplinasEnClaseAhora = clasesHoy.stream()
                    .filter(c -> claseEnCurso(c, ahora))
                    .map(c -> c.getDisciplina().getId())
                    .collect(java.util.stream.Collectors.toSet());
            for (Disciplina d : disciplinaRepository.findByCentroIdAndActivoTrue(centroId)) {
                // El acceso libre lo decide el plan del alumno (no la disciplina): solo planes que lo dan.
                List<Membresia> pagan = quienesPagan(usables, d, saldos, bloqueaAdeudo).stream()
                        .filter(m -> !soloClases(m)).toList();
                if (pagan.isEmpty()) continue;
                boolean ya = deHoy.stream().anyMatch(a -> a.getClase() == null && a.getDisciplina() != null
                        && a.getDisciplina().getId().equals(d.getId()));
                OpcionesAsistenciaDto.Opcion o = opcionLibre(d, pagan, saldos, ya, bloqueaAdeudo);
                // Mientras haya clase de esa disciplina, el acceso libre a ella queda cerrado.
                if (o.bloqueo() == null && disciplinasEnClaseAhora.contains(d.getId())) {
                    o = conBloqueo(o, "En este momento hay clase de " + d.getNombre() + ". El acceso libre es fuera del horario de clases.");
                }
                // Si ninguno de sus planes de acceso libre esta abierto a esta hora, se cierra (horario del plan).
                if (o.bloqueo() == null && pagan.stream().noneMatch(m -> m.getPlan().accesoLibreAbiertoA(ahora))) {
                    o = conBloqueo(o, "El acceso libre con tu plan es de " + pagan.get(0).getPlan().horarioAccesoLibre());
                }
                opciones.add(o);
            }
        }
        if (opciones.isEmpty()) {
            return sinOpciones(alumno, motivoSinClaseEnHorario(alumno, usables, clasesHoy, ahora));
        }
        return new OpcionesAsistenciaDto(alumno.getId(), alumno.getNombre(), alumno.getFotoUrl(), opciones, null);
    }

    /**
     * Registra una asistencia con la membresia indicada (o, si no viene, la primera que cubra
     * la disciplina). Valida que la membresia sirva hoy y cubra la disciplina, que no la haya
     * registrado ya hoy (misma clase, o mismo acceso libre) y Centro#permitirAccesoConAdeudo.
     * Si la compro hoy y todavia habia clase disponible, esta asistencia arranca su vigencia.
     * En planes por numero de clases descuenta una.
     */
    @Transactional
    public AsistenciaDto registrar(Usuario actor, AsistenciaRequest request) {
        return registrarEn(alcanceDe(actor), request);
    }

    private AsistenciaDto registrarEn(Alcance alcance, AsistenciaRequest request) {
        Long centroId = alcance.centroId();
        Centro centro = centroRepository.findById(centroId).orElseThrow();
        Alumno alumno = alumnoEnAlcance(alcance, request.alumnoId());

        Clase clase = null;
        if (request.claseId() != null) {
            clase = claseRepository.findById(request.claseId())
                    .filter(c -> c.getCentro().getId().equals(centroId))
                    .orElseThrow(() -> new ResourceNotFoundException("Clase no encontrada"));
            if (clase.getDiaSemana() != diaDeHoy()) {
                throw new IllegalStateException("La clase de " + clase.getDisciplina().getNombre() + " de las "
                        + clase.getHoraInicio() + " no es hoy");
            }
            assertClaseEnAlcance(alcance, clase);
        }
        Disciplina disciplina = clase != null ? clase.getDisciplina()
                : request.disciplinaId() != null
                        ? disciplinaRepository.findById(request.disciplinaId())
                                .filter(d -> d.getCentro().getId().equals(centroId))
                                .orElseThrow(() -> new ResourceNotFoundException("Disciplina no encontrada"))
                        : null;
        if (clase == null && disciplina != null && hayClaseEnCurso(alcance, disciplina, LocalTime.now())) {
            throw new IllegalStateException("En este momento hay clase de " + disciplina.getNombre()
                    + ". El acceso libre es fuera del horario de clases.");
        }
        final boolean accesoLibre = clase == null && disciplina != null;

        assertNoRegistradaHoy(alumno, clase, disciplina);

        Membresia membresia;
        if (request.membresiaId() != null) {
            membresia = membresiaRepository.findById(request.membresiaId())
                    .filter(m -> m.getAlumno().getId().equals(alumno.getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Membresía no encontrada"));
            if (!membresiaService.esUsableHoy(membresia)) {
                throw new IllegalStateException(membresiaService.motivoSinMembresia(alumno, disciplina));
            }
            if (!membresiaService.cubreDisciplina(membresia, disciplina)) {
                throw new IllegalStateException("La membresía «" + membresia.getPlanNombreSnapshot() + "» no incluye "
                        + (disciplina != null ? disciplina.getNombre() : "esta disciplina"));
            }
            if (accesoLibre && soloClases(membresia)) {
                throw new IllegalStateException("El plan «" + membresia.getPlanNombreSnapshot() + "» es por clases: elige a qué clase de "
                        + disciplina.getNombre() + " entra");
            }
        } else {
            membresia = membresiaService.usablesHoy(alumno).stream()
                    .filter(m -> membresiaService.cubreDisciplina(m, disciplina))
                    .filter(m -> !accesoLibre || !soloClases(m))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(membresiaService.motivoSinMembresia(alumno, disciplina)));
        }
        // Acceso libre: respeta el horario de acceso libre del plan del alumno.
        if (accesoLibre && membresia.getPlan() != null && !membresia.getPlan().accesoLibreAbiertoA(LocalTime.now())) {
            throw new IllegalStateException("El acceso libre con el plan «" + membresia.getPlanNombreSnapshot()
                    + "» es de " + membresia.getPlan().horarioAccesoLibre());
        }
        // Si la compro hoy con clase disponible, esta asistencia arranca su vigencia (y anularla no lo revierte).
        boolean arrancaMembresia = membresia.getEstado() == EstadoMembresia.PENDIENTE;
        membresia = membresiaService.arrancarSiEsSuDia(membresia);

        BigDecimal saldo = pagoMembresiaService.calcularSaldo(membresia);
        if (!centro.isPermitirAccesoConAdeudo() && saldo.signum() > 0) {
            throw new IllegalStateException(alumno.getNombre() + " tiene saldo pendiente de $" + saldo
                    + " y este centro no permite el acceso con adeudo");
        }

        Asistencia a = new Asistencia();
        if (clase != null) apartarLugar(alcance, a, alumno, clase, request.modoInscripcion());
        membresiaService.descontarClase(membresia);

        a.setCentro(centro);
        a.setAlumno(alumno);
        a.setDisciplina(disciplina);
        a.setClase(clase);
        a.setMembresia(membresia);
        a.setArrancoMembresia(arrancaMembresia);
        a.setRegistradoPor(alcance.registradoPor());
        a.setDispositivo(alcance.dispositivo());
        return toDto(asistenciaRepository.save(a));
    }

    /**
     * Deshace una asistencia de HOY registrada por error: le devuelve la clase a la membresia
     * (si es por clases), regresa la reserva a RESERVADA (o la cancela si se creo al pasar
     * lista "solo por hoy") y da de baja el horario fijo si se dio de alta en ese momento.
     * La asistencia queda guardada como anulada, con quien y por que.
     *
     * Si esa asistencia fue la que arranco la vigencia de la membresia, el inicio NO se
     * revierte: la membresia ya empezo a correr. Se devuelve un aviso para decirselo a quien anula.
     *
     * @return el aviso de que la membresia ya empezo a correr, o null.
     */
    @Transactional
    public String anular(Usuario actor, Long id, String motivo) {
        Long centroId = tenantScope.scopeId(actor);
        Asistencia a = asistenciaRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(centroId))
                .orElseThrow(() -> new ResourceNotFoundException("Asistencia no encontrada"));
        alumnoEnAlcance(alcanceDe(actor), a.getAlumno().getId());
        if (!a.getFecha().equals(LocalDate.now())) {
            throw new IllegalStateException("Solo se pueden anular las asistencias de hoy");
        }
        Membresia m = a.getMembresia();
        if (m != null && m.getClasesRestantes() != null) {
            m = bloqueoFilas.bloquear(Membresia.class, m.getId(), "Membresía no encontrada");
            m.setClasesRestantes(m.getClasesRestantes() + 1);
            membresiaRepository.save(m);
        }
        Reserva r = a.getReserva();
        if (r != null) {
            r.setEstado(a.isReservaCreadaAlRegistrar() ? EstadoReserva.CANCELADA : EstadoReserva.RESERVADA);
            reservaRepository.save(r);
        }
        InscripcionClase i = a.getInscripcionCreada();
        if (i != null && i.isActiva()) inscripcionService.cancelarInterna(actor, i);

        a.setAnulada(true);
        a.setAnuladaEn(java.time.LocalDateTime.now());
        a.setAnuladaPor(actor);
        a.setAnuladaMotivo(motivo.trim());
        asistenciaRepository.save(a);
        return a.isArrancoMembresia() && m != null ? avisoMembresiaYaCorre(m) : null;
    }

    private static String avisoMembresiaYaCorre(Membresia m) {
        return "Esta asistencia inició la membresía «" + m.getPlanNombreSnapshot() + "» el " + m.getFechaInicio()
                + ". La membresía ya empezó a correr y su inicio no se revierte al anular la asistencia.";
    }

    public AsistenciaDto toDto(Asistencia a) {
        Clase c = a.getClase();
        Membresia m = a.getMembresia();
        return new AsistenciaDto(
                a.getId(), a.getAlumno().getId(), a.getAlumno().getNombre(),
                a.getDisciplina() != null ? a.getDisciplina().getId() : null,
                a.getDisciplina() != null ? a.getDisciplina().getNombre() : null,
                c != null ? c.getId() : null,
                a.getFecha(), a.getHora(),
                c != null ? c.getHoraInicio() + "-" + c.getHoraFin() : null,
                m != null ? m.getPlanNombreSnapshot() : null,
                m != null ? m.getClasesRestantes() : null,
                lugar(a),
                a.getFecha().equals(LocalDate.now()),
                a.isArrancoMembresia() && m != null ? avisoMembresiaYaCorre(m) : null
        );
    }

    private static String lugar(Asistencia a) {
        if (a.getClase() == null) return null;
        if (a.getInscripcionCreada() != null) return "NUEVO_HORARIO_FIJO";
        if (a.getReserva() != null) return a.isReservaCreadaAlRegistrar() ? "SOLO_HOY" : "RESERVA";
        // Registros anteriores a esta regla no guardaban con que lugar entraron.
        return a.getMembresia() != null ? "HORARIO_FIJO" : null;
    }

    /**
     * Le asegura lugar en la clase de hoy: con su horario fijo o su reserva no hace falta nada
     * mas (la reserva queda ASISTIO). Si no tiene lugar, recepcion debio preguntarle
     * (modoInscripcion): con cupo, "SIEMPRE" le da ese horario fijo y "SOLO_HOY" le crea una
     * reserva solo para hoy. La clase se bloquea para que dos registros no se lleven el ultimo lugar.
     */
    private void apartarLugar(Alcance alcance, Asistencia a, Alumno alumno, Clase clase, String modo) {
        LocalDate hoy = LocalDate.now();
        Optional<InscripcionClase> fijo = inscripcionRepository.findFirstByAlumnoIdAndClaseIdAndActivaTrue(alumno.getId(), clase.getId())
                .filter(i -> !i.getFechaInicio().isAfter(hoy));
        if (fijo.isPresent()) {
            // Si habia avisado que hoy no venia, recupera su lugar solo si sigue libre.
            ausenciaRepository.findByInscripcionIdAndFecha(fijo.get().getId(), hoy)
                    .filter(x -> x.getTipo() == TipoAusenciaHorario.AVISO)
                    .ifPresent(inscripcionService::retomarLugar);
            return;
        }
        Optional<Reserva> reserva = reservaActiva(clase, alumno, hoy);
        if (reserva.isPresent()) {
            Reserva r = reserva.get();
            r.setEstado(EstadoReserva.ASISTIO);
            a.setReserva(reservaRepository.save(r));
            return;
        }
        if (modo == null) {
            throw new IllegalStateException(alumno.getNombre() + " no tiene lugar apartado en esta clase: "
                    + "confirma si se queda con este horario fijo o si solo entra hoy");
        }
        bloqueoFilas.bloquear(Clase.class, clase.getId(), "Clase no encontrada");
        if (cupoClase.disponibles(clase, hoy) <= 0) {
            throw new IllegalStateException("La clase de " + clase.getDisciplina().getNombre() + " de las " + clase.getHoraInicio()
                    + " está llena (" + lugares(clase.getCapacidadMaxima()) + "): solo pueden entrar quienes tienen ese horario fijo o reserva");
        }
        if ("SIEMPRE".equals(modo)) {
            if (alcance.registradoPor() == null) {
                throw new IllegalStateException("El cambio de horario fijo se hace en recepción");
            }
            a.setInscripcionCreada(inscripcionService.inscribir(alcance.registradoPor(), alumno, clase));
            return;
        }
        // Hay unique (clase, alumno, fecha): si tuvo una reserva cancelada hoy, se reutiliza.
        Reserva r = reservaRepository.findFirstByClaseIdAndAlumnoIdAndFecha(clase.getId(), alumno.getId(), hoy)
                .orElseGet(() -> {
                    Reserva nueva = new Reserva();
                    nueva.setCentro(clase.getCentro());
                    nueva.setClase(clase);
                    nueva.setAlumno(alumno);
                    nueva.setFecha(hoy);
                    return nueva;
                });
        r.setEstado(EstadoReserva.ASISTIO);
        a.setReserva(reservaRepository.save(r));
        a.setReservaCreadaAlRegistrar(true);
    }

    private static String lugares(int n) {
        return n + (n == 1 ? " lugar" : " lugares");
    }

    private Optional<Reserva> reservaActiva(Clase clase, Alumno alumno, LocalDate fecha) {
        return reservaRepository.findFirstByClaseIdAndAlumnoIdAndFecha(clase.getId(), alumno.getId(), fecha)
                .filter(r -> r.getEstado() == EstadoReserva.RESERVADA);
    }

    private Alumno alumnoEnAlcance(Alcance alcance, Long alumnoId) {
        Long centroId = alcance.centroId();
        Alumno alumno = alumnoRepository.findById(alumnoId)
                .filter(al -> al.getCentro().getId().equals(centroId) && al.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        if (alcance.instructor() != null && !alcanceInstructor.esAlumnoDeSusClases(alcance.instructor(), centroId, alumno.getId())) {
            throw new IllegalStateException(alumno.getNombre() + " no esta registrado a tus clases");
        }
        return alumno;
    }

    /**
     * Hallazgo M8: registrar aplica las mismas reglas que "opciones": clase y disciplina activas,
     * de una sucursal del alcance y, para un instructor acotado, una de sus clases. (La ventana
     * de horario no se exige aqui: "Pasar lista por clase" puede marcar a quien llego tarde.)
     */
    private static void assertClaseEnAlcance(Alcance alcance, Clase clase) {
        if (!clase.isActivo() || !clase.getDisciplina().isActivo()) {
            throw new IllegalStateException("La clase de " + clase.getDisciplina().getNombre() + " de las "
                    + clase.getHoraInicio() + " ya no está activa");
        }
        if (alcance.sucursales() != null && !alcance.sucursales().contains(clase.getSucursal().getId())) {
            throw new ResourceNotFoundException("Clase no encontrada");
        }
        if (alcance.clasesInstructor() != null && !alcance.clasesInstructor().contains(clase.getId())) {
            throw new IllegalStateException("Solo puedes pasar lista en tus clases");
        }
    }

    /** Clases activas de hoy en las sucursales del alcance (y, si es instructor acotado, solo las suyas). */
    private List<Clase> clasesDeHoy(Alcance alcance) {
        DiaSemana hoy = diaDeHoy();
        Set<Long> sucursales = alcance.sucursales();
        Set<Long> delInstructor = alcance.clasesInstructor();
        return claseRepository.findByCentroIdAndActivoTrue(alcance.centroId()).stream()
                .filter(c -> c.getDiaSemana() == hoy && c.getDisciplina().isActivo())
                .filter(c -> sucursales == null || sucursales.contains(c.getSucursal().getId()))
                .filter(c -> delInstructor == null || delInstructor.contains(c.getId()))
                .sorted(Comparator.comparing(Clase::getHoraInicio))
                .toList();
    }

    private static boolean enHorario(Clase c, LocalTime ahora) {
        return !ahora.isBefore(c.getHoraInicio().minusMinutes(MINUTOS_ANTES_DE_CLASE)) && !ahora.isAfter(c.getHoraFin());
    }

    /** Clase en curso AHORA (estricto, sin el margen previo de enHorario): se usa para cerrar el
     * acceso libre a esa disciplina mientras el area esta ocupada por una clase. */
    private static boolean claseEnCurso(Clase c, LocalTime ahora) {
        return !ahora.isBefore(c.getHoraInicio()) && ahora.isBefore(c.getHoraFin());
    }

    /** True si hoy hay una clase de esa disciplina en curso ahora mismo dentro del alcance (sucursal). */
    private boolean hayClaseEnCurso(Alcance alcance, Disciplina disciplina, LocalTime ahora) {
        return clasesDeHoy(alcance).stream()
                .anyMatch(c -> c.getDisciplina().getId().equals(disciplina.getId()) && claseEnCurso(c, ahora));
    }

    private static DiaSemana diaDeHoy() {
        return DiaSemana.values()[LocalDate.now().getDayOfWeek().getValue() - 1];
    }

    private List<Membresia> quienesPagan(List<Membresia> usables, Disciplina d, Map<Long, BigDecimal> saldos, boolean bloqueaAdeudo) {
        return usables.stream()
                .filter(m -> membresiaService.cubreDisciplina(m, d))
                .sorted(ordenRecomendado(saldos, bloqueaAdeudo))
                .toList();
    }

    /**
     * Cual membresia conviene usar cuando varias cubren lo mismo: si el centro bloquea el
     * acceso con adeudo, primero las que no deben; luego la que no consume nada (sin limite
     * de clases), luego la que vence antes, y al final la que tiene menos clases por usar.
     */
    private static Comparator<Membresia> ordenRecomendado(Map<Long, BigDecimal> saldos, boolean bloqueaAdeudo) {
        Comparator<Membresia> orden = Comparator.comparing(m -> m.getClasesRestantes() != null);
        if (bloqueaAdeudo) {
            orden = Comparator.<Membresia, Boolean>comparing(m -> saldos.get(m.getId()).signum() > 0).thenComparing(orden);
        }
        return orden
                .thenComparing(Membresia::getFechaFin, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Membresia::getClasesRestantes, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private OpcionesAsistenciaDto.Opcion opcionClase(Clase c, List<Membresia> pagan, Map<Long, BigDecimal> saldos,
                                                     boolean yaRegistrada, boolean bloqueaAdeudo,
                                                     boolean horarioFijo, boolean reservada, long lugares) {
        boolean requiereInscripcion = !horarioFijo && !reservada;
        String bloqueo = bloqueoComun(yaRegistrada, " a esta clase", pagan, saldos, bloqueaAdeudo);
        if (bloqueo == null && requiereInscripcion && lugares <= 0) {
            bloqueo = "Clase llena (" + lugares(c.getCapacidadMaxima()) + ") y no tiene este horario fijo ni reserva";
        }
        return new OpcionesAsistenciaDto.Opcion(
                c.getId(), c.getDisciplina().getId(), c.getDisciplina().getNombre(), false, c.getDiaSemana().name(),
                c.getHoraInicio(), c.getHoraFin(), c.getSucursal().getNombre(),
                c.getInstructor() != null ? c.getInstructor().getNombre() : null,
                membresiasOpcion(pagan, saldos), yaRegistrada, bloqueo,
                horarioFijo, reservada, requiereInscripcion && !yaRegistrada, lugares, c.getCapacidadMaxima());
    }

    private static OpcionesAsistenciaDto.Opcion conBloqueo(OpcionesAsistenciaDto.Opcion o, String bloqueo) {
        return new OpcionesAsistenciaDto.Opcion(o.claseId(), o.disciplinaId(), o.disciplinaNombre(), o.accesoLibre(), o.diaSemana(),
                o.horaInicio(), o.horaFin(), o.sucursalNombre(), o.instructorNombre(), o.membresias(), o.yaRegistrada(), bloqueo,
                o.horarioFijo(), o.reservada(), o.requiereInscripcion(), o.lugaresDisponibles(), o.capacidad());
    }

    /** El plan del alumno es "por clases": no da acceso libre (el tipo de acceso vive en el plan). */
    private static boolean soloClases(Membresia m) {
        return m.getPlan() != null && !m.getPlan().daAccesoLibre();
    }

    private OpcionesAsistenciaDto.Opcion opcionLibre(Disciplina d, List<Membresia> pagan, Map<Long, BigDecimal> saldos,
                                                     boolean yaRegistrada, boolean bloqueaAdeudo) {
        return new OpcionesAsistenciaDto.Opcion(
                null, d.getId(), d.getNombre(), true, null, null, null, null, null,
                membresiasOpcion(pagan, saldos), yaRegistrada,
                bloqueoComun(yaRegistrada, " a " + d.getNombre(), pagan, saldos, bloqueaAdeudo),
                false, false, false, null, null);
    }

    private static String bloqueoComun(boolean yaRegistrada, String aQue, List<Membresia> pagan,
                                       Map<Long, BigDecimal> saldos, boolean bloqueaAdeudo) {
        if (yaRegistrada) return "Ya registró su asistencia de hoy" + aQue;
        BigDecimal saldo = saldos.get(pagan.get(0).getId());
        if (bloqueaAdeudo && saldo.signum() > 0) {
            return "Tiene saldo pendiente de $" + saldo + " y este centro no permite el acceso con adeudo";
        }
        return null;
    }

    private static List<OpcionesAsistenciaDto.MembresiaOpcion> membresiasOpcion(List<Membresia> pagan, Map<Long, BigDecimal> saldos) {
        return pagan.stream()
                .map(m -> new OpcionesAsistenciaDto.MembresiaOpcion(m.getId(), m.getPlanNombreSnapshot(),
                        m.getTipoPlanSnapshot().name(), m.getClasesRestantes(), m.getFechaFin(), saldos.get(m.getId())))
                .toList();
    }

    private String motivoSinClaseEnHorario(Alumno alumno, List<Membresia> usables, List<Clase> clasesHoy, LocalTime ahora) {
        Optional<Clase> proxima = clasesHoy.stream()
                .filter(c -> c.getHoraInicio().isAfter(ahora))
                .filter(c -> usables.stream().anyMatch(m -> membresiaService.cubreDisciplina(m, c.getDisciplina())))
                .findFirst();
        return proxima
                .map(c -> alumno.getNombre() + " no tiene una clase en este horario. Su próxima clase hoy es "
                        + c.getDisciplina().getNombre() + " a las " + c.getHoraInicio()
                        + " (se puede pasar lista desde " + MINUTOS_ANTES_DE_CLASE + " min antes)")
                .orElse(alumno.getNombre() + " no tiene más clases hoy que cubra su membresía, ni acceso libre");
    }

    private void assertNoRegistradaHoy(Alumno alumno, Clase clase, Disciplina disciplina) {
        if (clase == null && disciplina == null) return;
        asistenciaRepository.findByAlumnoIdAndFecha(alumno.getId(), LocalDate.now()).stream()
                .filter(a -> clase != null
                        ? a.getClase() != null && a.getClase().getId().equals(clase.getId())
                        : a.getClase() == null && a.getDisciplina() != null && a.getDisciplina().getId().equals(disciplina.getId()))
                .findFirst()
                .ifPresent(a -> {
                    throw new IllegalStateException(alumno.getNombre() + " ya registró su asistencia de hoy a "
                            + disciplina.getNombre() + " (a las " + a.getHora().withNano(0) + ")");
                });
    }

    private static OpcionesAsistenciaDto sinOpciones(Alumno alumno, String motivo) {
        return new OpcionesAsistenciaDto(alumno.getId(), alumno.getNombre(), alumno.getFotoUrl(), List.of(), motivo);
    }
}
