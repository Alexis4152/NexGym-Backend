package com.nexora.sport.service;

import com.nexora.sport.dto.AlumnoClaseDto;
import com.nexora.sport.dto.ClaseDisponibleDto;
import com.nexora.sport.dto.ClaseDto;
import com.nexora.sport.dto.ClaseRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Clase;
import com.nexora.sport.model.DiaSemana;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.EstadoReserva;
import com.nexora.sport.model.Instructor;
import com.nexora.sport.model.Lugar;
import com.nexora.sport.model.Reserva;
import com.nexora.sport.model.Sucursal;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.ClaseRepository;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.repository.InscripcionClaseRepository;
import com.nexora.sport.repository.InstructorRepository;
import com.nexora.sport.repository.LugarRepository;
import com.nexora.sport.repository.ReservaRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ClaseService {

    private final ClaseRepository claseRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final InstructorRepository instructorRepository;
    private final LugarRepository lugarRepository;
    private final SucursalRepository sucursalRepository;
    private final CentroRepository centroRepository;
    private final ReservaRepository reservaRepository;
    private final TenantScope tenantScope;
    private final NotificacionService notificacionService;
    private final AlcanceInstructorService alcanceInstructor;
    private final CupoClaseService cupoClase;
    private final InscripcionClaseRepository inscripcionRepository;

    public ClaseService(ClaseRepository claseRepository, DisciplinaRepository disciplinaRepository,
                         InstructorRepository instructorRepository, LugarRepository lugarRepository,
                         SucursalRepository sucursalRepository, CentroRepository centroRepository,
                         ReservaRepository reservaRepository, TenantScope tenantScope,
                         NotificacionService notificacionService, AlcanceInstructorService alcanceInstructor,
                         CupoClaseService cupoClase, InscripcionClaseRepository inscripcionRepository) {
        this.alcanceInstructor = alcanceInstructor;
        this.cupoClase = cupoClase;
        this.inscripcionRepository = inscripcionRepository;
        this.claseRepository = claseRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.instructorRepository = instructorRepository;
        this.lugarRepository = lugarRepository;
        this.sucursalRepository = sucursalRepository;
        this.centroRepository = centroRepository;
        this.reservaRepository = reservaRepository;
        this.tenantScope = tenantScope;
        this.notificacionService = notificacionService;
    }

    /** Filtra por la SUCURSAL ACTIVA (una sola, ver TenantScope#sucursalActivaId) --
     * no por todas las autorizadas: si Carlos administra Centro+Norte pero esta
     * trabajando en Norte, aqui solo debe ver las clases de Norte. Para cambiar que
     * vera, el frontend cambia de sucursal activa, no hace falta otro endpoint. */
    @Transactional(readOnly = true)
    public PageResponse<ClaseDto> listar(Usuario actor, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        Long sucursalActiva = tenantScope.sucursalActivaId(actor);
        Set<Long> sucursalIds = sucursalActiva == null ? null : Set.of(sucursalActiva);
        Long instructorId = instructorPropioSiAplica(actor);
        return PageResponse.of(claseRepository.buscarEnAlcance(centroId, sucursalIds, instructorId, pageable), this::toDto);
    }

    /** Si el actor es OPERATIVO y su cuenta esta ligada a una ficha de Instructor, acota
     * las clases a las suyas (Caso 5/13 del encargo: "Instructor A no ve clases de B").
     * Dueno/Supervisor/Admin nunca se acotan asi, aunque tengan una ficha de instructor. */
    private Long instructorPropioSiAplica(Usuario actor) {
        return alcanceInstructor.instructorAcotado(actor).map(Instructor::getId).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<ClaseDto> listarActivas(Usuario actor) {
        Long instructorId = instructorPropioSiAplica(actor);
        return claseRepository.findByCentroIdAndActivoTrue(tenantScope.scopeId(actor)).stream()
                .filter(c -> instructorId == null || (c.getInstructor() != null && c.getInstructor().getId().equals(instructorId)))
                .map(this::toDto).toList();
    }

    /** Alumnos registrados a una clase, solo lectura. Un instructor solo puede ver los de sus
     * propias clases (ver AlcanceInstructorService). */
    @Transactional(readOnly = true)
    public List<AlumnoClaseDto> alumnosDeClase(Usuario actor, Long claseId) {
        Long centroId = tenantScope.scopeId(actor);
        Clase clase = buscar(claseId);
        AlcanceCentro.exigir(clase.getCentro(), centroId, "Clase no encontrada");
        Long instructorId = instructorPropioSiAplica(actor);
        if (instructorId != null && (clase.getInstructor() == null || !clase.getInstructor().getId().equals(instructorId))) {
            throw new ResourceNotFoundException("Clase no encontrada");
        }
        return alcanceInstructor.alumnosDeClases(centroId, List.of(clase), null,
                        org.springframework.data.domain.PageRequest.of(0, 500, org.springframework.data.domain.Sort.by("nombre")))
                .stream()
                .map(a -> new AlumnoClaseDto(a.getId(), a.getNombre(), a.getFotoUrl(), a.getTelefono(), a.getEmail(),
                        a.getEstado() != null ? a.getEstado().name() : null))
                .toList();
    }

    /** Disponibilidad de mostrador (seccion 26 del encargo de jerarquias): a diferencia
     * de {@link #listar}, esto ignora a proposito el alcance por sucursal del actor -- un
     * Admin/Operativo acotado a Sucursal X necesita ver el cupo de TODAS las sucursales
     * del centro para poder decirle a un cliente "en tal otra sucursal si hay lugar",
     * sin exponer instructor ni roster (ver ClaseDisponibleDto). */
    @Transactional(readOnly = true)
    public List<ClaseDisponibleDto> disponibilidad(Usuario actor) {
        Long centroId = tenantScope.scopeId(actor);
        Long instructorId = instructorPropioSiAplica(actor);
        return claseRepository.findByCentroIdAndActivoTrue(centroId).stream()
                // Un instructor tampoco ve aqui las clases de los demas.
                .filter(c -> instructorId == null || (c.getInstructor() != null && c.getInstructor().getId().equals(instructorId)))
                .map(c -> {
                    LocalDate proximaFecha = proximaOcurrencia(c.getDiaSemana());
                    // Reservas sueltas + horarios fijos vigentes (ver CupoClaseService).
                    long reservados = cupoClase.ocupados(c, proximaFecha);
                    long disponible = Math.max(0, c.getCapacidadMaxima() - reservados);
                    return new ClaseDisponibleDto(
                            c.getId(), c.getSucursal().getNombre(), c.getDisciplina().getNombre(),
                            c.getDiaSemana().name(), String.valueOf(c.getHoraInicio()), String.valueOf(c.getHoraFin()),
                            c.getCapacidadMaxima(), reservados, disponible);
                })
                .sorted((a, b) -> a.sucursalNombre().compareTo(b.sucursalNombre()))
                .toList();
    }

    /** Proxima fecha (hoy inclusive) en la que cae ese dia de la semana. */
    private LocalDate proximaOcurrencia(DiaSemana dia) {
        LocalDate hoy = LocalDate.now();
        java.time.DayOfWeek objetivo = java.time.DayOfWeek.valueOf(mapDia(dia));
        int diff = (objetivo.getValue() - hoy.getDayOfWeek().getValue() + 7) % 7;
        return hoy.plusDays(diff);
    }

    private String mapDia(DiaSemana dia) {
        return switch (dia) {
            case LUNES -> "MONDAY";
            case MARTES -> "TUESDAY";
            case MIERCOLES -> "WEDNESDAY";
            case JUEVES -> "THURSDAY";
            case VIERNES -> "FRIDAY";
            case SABADO -> "SATURDAY";
            case DOMINGO -> "SUNDAY";
        };
    }

    private Clase buscar(Long id) {
        return claseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Clase no encontrada"));
    }

    /** Clase del centro del actor y de una sucursal que administra (hallazgo C1). */
    private Clase buscarEnAlcance(Usuario actor, Long id) {
        Clase clase = buscar(id);
        AlcanceCentro.exigir(clase.getCentro(), tenantScope.scopeId(actor), "Clase no encontrada");
        if (clase.getSucursal() != null && !tenantScope.sucursalPermite(actor, clase.getSucursal().getId())) {
            throw new ResourceNotFoundException("Clase no encontrada");
        }
        return clase;
    }

    @Transactional
    public ClaseDto crear(Usuario actor, ClaseRequest request) {
        Clase clase = new Clase();
        clase.setCentro(centroRepository.getReferenceById(tenantScope.scopeId(actor)));
        aplicar(actor, clase, request, null);
        clase = claseRepository.save(clase);
        notificacionService.notificarAdminClaseNueva(clase);
        notificacionService.notificarInstructorClaseAsignada(clase);
        return toDto(clase);
    }

    @Transactional
    public ClaseDto actualizar(Usuario actor, Long id, ClaseRequest request) {
        Clase clase = buscarEnAlcance(actor, id);
        var horaInicioAnterior = clase.getHoraInicio();
        var horaFinAnterior = clase.getHoraFin();
        var diaAnterior = clase.getDiaSemana();
        Long instructorAnteriorId = clase.getInstructor() != null ? clase.getInstructor().getId() : null;
        var horariosFijos = inscripcionRepository.findByClaseIdAndActivaTrue(clase.getId());
        validarHorariosFijos(clase, horariosFijos, request);

        aplicar(actor, clase, request, id);
        clase = claseRepository.save(clase);

        notificarCambiosAFuturasReservas(clase, horaInicioAnterior, horaFinAnterior, instructorAnteriorId);
        Long instructorNuevoId = clase.getInstructor() != null ? clase.getInstructor().getId() : null;
        if (!Objects.equals(instructorAnteriorId, instructorNuevoId)) {
            notificacionService.notificarInstructorClaseAsignada(clase);
        }
        boolean cambioHorario = clase.getDiaSemana() != diaAnterior
                || !clase.getHoraInicio().equals(horaInicioAnterior) || !clase.getHoraFin().equals(horaFinAnterior);
        for (var i : horariosFijos) {
            if (cambioHorario) {
                notificacionService.notificarHorarioFijoCambiado(i, diaAnterior.name().toLowerCase(), String.valueOf(horaInicioAnterior));
            }
            if (!Objects.equals(instructorAnteriorId, instructorNuevoId)) {
                notificacionService.notificarHorarioFijoInstructorCambiado(i, clase.getInstructor() != null ? clase.getInstructor().getNombre() : null);
            }
        }
        return toDto(clase);
    }

    /**
     * Una clase con horarios fijos no puede quedar con menos capacidad que alumnos inscritos, ni
     * moverse a un dia/hora que se cruce con otro horario fijo de alguno de ellos.
     */
    private void validarHorariosFijos(Clase clase, List<com.nexora.sport.model.InscripcionClase> horariosFijos, ClaseRequest request) {
        if (horariosFijos.isEmpty()) return;
        if (request.capacidadMaxima() < horariosFijos.size()) {
            throw new IllegalStateException("La clase tiene " + horariosFijos.size() + " alumnos con horario fijo: la capacidad no puede "
                    + "ser menor a " + horariosFijos.size() + ". Da de baja algunos horarios primero.");
        }
        DiaSemana diaNuevo;
        try {
            diaNuevo = DiaSemana.valueOf(request.diaSemana().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return; // aplicar() rechaza el dia invalido con su propio mensaje
        }
        boolean cambia = diaNuevo != clase.getDiaSemana()
                || !request.horaInicio().equals(clase.getHoraInicio()) || !request.horaFin().equals(clase.getHoraFin());
        if (!cambia) return;
        List<String> conCruce = horariosFijos.stream()
                .filter(i -> inscripcionRepository.existeCruceHorario(i.getAlumno().getId(), diaNuevo,
                        request.horaInicio(), request.horaFin(), clase.getId()))
                .map(i -> i.getAlumno().getNombre())
                .toList();
        if (!conCruce.isEmpty()) {
            throw new IllegalStateException("El nuevo horario se cruza con otro horario fijo de: " + String.join(", ", conCruce)
                    + ". Ajusta sus horarios antes de cambiar la clase.");
        }
    }

    private void notificarCambiosAFuturasReservas(Clase clase, java.time.LocalTime horaInicioAnterior,
                                                    java.time.LocalTime horaFinAnterior, Long instructorAnteriorId) {
        boolean cambioHorario = !clase.getHoraInicio().equals(horaInicioAnterior) || !clase.getHoraFin().equals(horaFinAnterior);
        Long instructorNuevoId = clase.getInstructor() != null ? clase.getInstructor().getId() : null;
        boolean cambioInstructor = !Objects.equals(instructorAnteriorId, instructorNuevoId);
        if (!cambioHorario && !cambioInstructor) return;

        List<Reserva> afectadas = reservaRepository.findByClaseIdAndEstadoAndFechaGreaterThanEqual(
                clase.getId(), EstadoReserva.RESERVADA, LocalDate.now());
        for (Reserva r : afectadas) {
            if (cambioHorario) {
                notificacionService.notificarClaseHorarioCambiado(r, String.valueOf(horaInicioAnterior), String.valueOf(clase.getHoraInicio()));
            }
            if (cambioInstructor) {
                Instructor nuevo = clase.getInstructor();
                notificacionService.notificarClaseInstructorCambiado(r, nuevo != null ? nuevo.getNombre() : null);
            }
        }
    }

    @Transactional
    public void desactivar(Usuario actor, Long id) {
        Clase clase = buscarEnAlcance(actor, id);
        clase.setActivo(false);
        claseRepository.save(clase);

        // Cancela en cascada las reservas futuras y avisa a cada alumno (seccion 11.C del encargo).
        List<Reserva> afectadas = reservaRepository.findByClaseIdAndEstadoAndFechaGreaterThanEqual(
                clase.getId(), EstadoReserva.RESERVADA, LocalDate.now());
        for (Reserva r : afectadas) {
            r.setEstado(EstadoReserva.CANCELADA);
        }
        reservaRepository.saveAll(afectadas);
        for (Reserva r : afectadas) {
            notificacionService.notificarClaseCanceladaPorReserva(r);
        }
        // Los horarios fijos a esa clase tambien terminan.
        var inscripciones = inscripcionRepository.findByClaseIdAndActivaTrue(clase.getId());
        inscripciones.forEach(i -> { i.setActiva(false); i.setCanceladaEn(java.time.LocalDateTime.now()); });
        inscripcionRepository.saveAll(inscripciones);
        inscripciones.forEach(notificacionService::notificarHorarioFijoCancelado);
        notificacionService.notificarInstructorClaseCancelada(clase);
    }

    /** Colchon minimo de viaje entre sucursales (seccion 33 del encargo): si el instructor ya
     * da clase ese mismo dia en OTRA sucursal, la nueva clase debe quedar al menos 90 minutos
     * antes de que empiece esa otra clase o despues de que termine -- no aplica entre clases
     * de la MISMA sucursal (ahi no hay traslado de por medio, el solape exacto ya lo bloquea
     * existeConflictoInstructor). Ejemplo del encargo: 7:00-8:30 en Sucursal A bloquea
     * Sucursal B hasta las 10:00; si ademas hay 11:00-12:30 en Sucursal A, no queda ningun
     * hueco valido y se informa explicitamente en el mensaje. */
    private static final int COLCHON_ENTRE_SUCURSALES_MINUTOS = 90;

    private void validarColchonEntreSucursales(Instructor instructor, Sucursal sucursalNueva, DiaSemana dia,
                                                 LocalTime horaInicio, LocalTime horaFin, Long excludeId) {
        List<Clase> clasesDelDia = claseRepository.findByInstructorIdAndDiaSemanaAndActivoTrue(instructor.getId(), dia);
        for (Clase otra : clasesDelDia) {
            if (excludeId != null && otra.getId().equals(excludeId)) continue;
            if (otra.getSucursal().getId().equals(sucursalNueva.getId())) continue;

            Duration colchon;
            if (!otra.getHoraFin().isAfter(horaInicio)) {
                colchon = Duration.between(otra.getHoraFin(), horaInicio);
            } else if (!otra.getHoraInicio().isBefore(horaFin)) {
                colchon = Duration.between(horaFin, otra.getHoraInicio());
            } else {
                colchon = Duration.ZERO; // se solapan -- existeConflictoInstructor ya debio bloquear esto antes
            }
            if (colchon.toMinutes() < COLCHON_ENTRE_SUCURSALES_MINUTOS) {
                throw new IllegalArgumentException(
                        "No se puede asignar esta clase a " + instructor.getNombre() + ": tiene otra clase en "
                                + otra.getSucursal().getNombre() + " de " + otra.getHoraInicio() + " a " + otra.getHoraFin()
                                + ". Se requieren al menos " + COLCHON_ENTRE_SUCURSALES_MINUTOS
                                + " minutos entre clases de distintas sucursales; elige un horario con ese margen disponible.");
            }
        }
    }

    private void aplicar(Usuario actor, Clase clase, ClaseRequest request, Long excludeId) {
        if (!request.horaFin().isAfter(request.horaInicio())) {
            throw new IllegalArgumentException("La hora de fin debe ser posterior a la hora de inicio");
        }
        if (request.capacidadMaxima() <= 0) {
            throw new IllegalArgumentException("El cupo maximo debe ser mayor a cero");
        }

        Long centroId = tenantScope.scopeId(actor);
        Sucursal sucursal = sucursalRepository.findById(request.sucursalId())
                .orElseThrow(() -> new ResourceNotFoundException("Sucursal no encontrada"));
        AlcanceCentro.exigir(sucursal.getCentro(), centroId, "Sucursal no encontrada");
        if (!tenantScope.sucursalPermite(actor, sucursal.getId())) {
            throw new ResourceNotFoundException("Sucursal no encontrada");
        }
        Disciplina disciplina = disciplinaRepository.findById(request.disciplinaId())
                .orElseThrow(() -> new ResourceNotFoundException("Disciplina no encontrada"));
        AlcanceCentro.exigir(disciplina.getCentro(), centroId, "Disciplina no encontrada");
        if (!disciplina.permiteClases()) {
            throw new IllegalArgumentException(disciplina.getNombre() + " es de acceso libre: no lleva clases. "
                    + "Si también quieres darle clases, cámbiala a «Acceso libre y clases» en Disciplinas.");
        }

        Lugar lugar = null;
        if (request.lugarId() != null) {
            lugar = lugarRepository.findById(request.lugarId())
                    .orElseThrow(() -> new ResourceNotFoundException("Instalacion no encontrada"));
            AlcanceCentro.exigir(lugar.getCentro(), centroId, "Instalacion no encontrada");
            if (!lugar.isActivo()) {
                throw new IllegalArgumentException("La instalacion seleccionada no esta activa");
            }
            if (!lugar.getSucursal().getId().equals(sucursal.getId())) {
                throw new IllegalArgumentException("La instalacion no pertenece a la sucursal seleccionada");
            }
            boolean compatible = lugar.getDisciplinas().isEmpty()
                    || lugar.getDisciplinas().stream().anyMatch(d -> d.getId().equals(disciplina.getId()));
            if (!compatible) {
                throw new IllegalArgumentException("La instalacion no esta habilitada para esta disciplina");
            }
            if (lugar.getCapacidadMaxima() != null && request.capacidadMaxima() > lugar.getCapacidadMaxima()
                    && !tenantScope.isAdminOSuperior(actor)) {
                throw new IllegalArgumentException(
                        "El cupo excede la capacidad de la instalacion (" + lugar.getCapacidadMaxima()
                                + "); solo un administrador puede autorizarlo");
            }
        } else if (disciplina.isRequiereInstalacion()) {
            throw new IllegalArgumentException("Esta disciplina requiere seleccionar una instalacion");
        }

        DiaSemana dia = DiaSemana.valueOf(request.diaSemana());
        if (lugar != null && claseRepository.existeConflictoLugar(
                lugar.getId(), dia, request.horaInicio(), request.horaFin(), excludeId)) {
            throw new IllegalArgumentException("Ya existe otra clase en esa instalacion en ese horario");
        }
        Instructor instructor = null;
        if (request.instructorId() != null) {
            if (claseRepository.existeConflictoInstructor(
                    request.instructorId(), dia, request.horaInicio(), request.horaFin(), excludeId)) {
                throw new IllegalArgumentException("El instructor ya tiene otra clase asignada en ese horario");
            }
            instructor = instructorRepository.findById(request.instructorId())
                    .orElseThrow(() -> new ResourceNotFoundException("Instructor no encontrado"));
            AlcanceCentro.exigir(instructor.getCentro(), centroId, "Instructor no encontrado");
            boolean disponibleEnSucursal = instructor.getSucursales().isEmpty()
                    || instructor.getSucursales().stream().anyMatch(s -> s.getId().equals(sucursal.getId()));
            if (!disponibleEnSucursal) {
                throw new IllegalArgumentException("Este instructor no esta disponible en la sucursal seleccionada");
            }
            validarColchonEntreSucursales(instructor, sucursal, dia, request.horaInicio(), request.horaFin(), excludeId);
        }

        clase.setSucursal(sucursal);
        clase.setDisciplina(disciplina);
        clase.setInstructor(instructor);
        clase.setDiaSemana(dia);
        clase.setHoraInicio(request.horaInicio());
        clase.setHoraFin(request.horaFin());
        clase.setLugar(lugar);
        clase.setCapacidadMaxima(request.capacidadMaxima());
    }

    public ClaseDto toDto(Clase c) {
        return new ClaseDto(
                c.getId(), c.getSucursal().getId(), c.getSucursal().getNombre(),
                c.getDisciplina().getId(), c.getDisciplina().getNombre(),
                c.getInstructor() != null ? c.getInstructor().getId() : null,
                c.getInstructor() != null ? c.getInstructor().getNombre() : null,
                c.getDiaSemana().name(), c.getHoraInicio(), c.getHoraFin(),
                c.getLugar() != null ? c.getLugar().getId() : null,
                c.getLugar() != null ? c.getLugar().getNombre() : null,
                c.getLugar() != null ? c.getLugar().ubicacion() : null,
                c.getCapacidadMaxima(), c.isActivo()
        );
    }
}
