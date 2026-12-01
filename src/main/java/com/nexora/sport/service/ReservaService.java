package com.nexora.sport.service;

import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.dto.ReservaDto;
import com.nexora.sport.dto.ReservaRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.AlumnoRepository;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.ClaseRepository;
import com.nexora.sport.repository.InscripcionClaseRepository;
import com.nexora.sport.repository.ReservaRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservaService {

    private final ReservaRepository reservaRepository;
    private final ClaseRepository claseRepository;
    private final AlumnoRepository alumnoRepository;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;
    private final NotificacionService notificacionService;
    private final AlcanceInstructorService alcanceInstructor;
    private final CupoClaseService cupoClase;
    private final InscripcionClaseRepository inscripcionRepository;

    public ReservaService(ReservaRepository reservaRepository, ClaseRepository claseRepository,
                           AlumnoRepository alumnoRepository, CentroRepository centroRepository,
                           TenantScope tenantScope, NotificacionService notificacionService,
                           AlcanceInstructorService alcanceInstructor, CupoClaseService cupoClase,
                           InscripcionClaseRepository inscripcionRepository) {
        this.alcanceInstructor = alcanceInstructor;
        this.cupoClase = cupoClase;
        this.inscripcionRepository = inscripcionRepository;
        this.reservaRepository = reservaRepository;
        this.claseRepository = claseRepository;
        this.alumnoRepository = alumnoRepository;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
        this.notificacionService = notificacionService;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservaDto> listar(Usuario actor, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        var instructor = alcanceInstructor.instructorAcotado(actor);
        if (instructor.isPresent()) {
            var claseIds = alcanceInstructor.claseIds(instructor.get());
            if (claseIds.isEmpty()) return PageResponse.of(org.springframework.data.domain.Page.empty(pageable), this::toDto);
            return PageResponse.of(reservaRepository.findByCentroIdAndClaseIdIn(centroId, claseIds, pageable), this::toDto);
        }
        return PageResponse.of(reservaRepository.findByCentroId(centroId, pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservaDto> listarPorAlumno(Usuario actor, Long alumnoId, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        Alumno alumno = alumnoRepository.findById(alumnoId)
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centroId))
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        var instructor = alcanceInstructor.instructorAcotado(actor);
        if (instructor.isPresent()) {
            // Solo las reservas del alumno en las clases de este instructor.
            var claseIds = alcanceInstructor.claseIds(instructor.get());
            if (claseIds.isEmpty()) return PageResponse.of(org.springframework.data.domain.Page.empty(pageable), this::toDto);
            return PageResponse.of(reservaRepository.findByAlumnoIdAndClaseIdIn(alumno.getId(), claseIds, pageable), this::toDto);
        }
        return PageResponse.of(reservaRepository.findByAlumnoId(alumno.getId(), pageable), this::toDto);
    }

    @Transactional
    public ReservaDto crear(Usuario actor, ReservaRequest request) {
        // Inscribir alumnos a una clase no es tarea del instructor (solo consulta su lista).
        alcanceInstructor.assertNoEsInstructor(actor);
        Long centroId = tenantScope.scopeId(actor);
        Clase clase = claseRepository.findById(request.claseId())
                .orElseThrow(() -> new ResourceNotFoundException("Clase no encontrada"));
        AlcanceCentro.exigir(clase.getCentro(), centroId, "Clase no encontrada");
        if (clase.getSucursal() != null && !tenantScope.sucursalPermite(actor, clase.getSucursal().getId())) {
            throw new ResourceNotFoundException("Clase no encontrada");
        }
        Alumno alumno = alumnoRepository.findById(request.alumnoId())
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
        AlcanceCentro.exigir(alumno.getCentro(), centroId, "Alumno no encontrado");
        validarFecha(clase, request.fecha());

        if (reservaRepository.existsByClaseIdAndAlumnoIdAndFecha(clase.getId(), alumno.getId(), request.fecha())) {
            throw new IllegalStateException("El alumno ya tiene una reserva para esa clase y fecha");
        }
        if (reservaRepository.existeConflictoHorarioAlumno(alumno.getId(), request.fecha(),
                clase.getHoraInicio(), clase.getHoraFin(), EstadoReserva.CANCELADA)) {
            throw new IllegalStateException("El alumno ya tiene otra clase inscrita en ese mismo horario");
        }
        if (inscripcionRepository.findFirstByAlumnoIdAndClaseIdAndActivaTrue(alumno.getId(), clase.getId()).isPresent()) {
            throw new IllegalStateException(alumno.getNombre() + " ya tiene esta clase como horario fijo: su lugar ya está apartado");
        }
        long ocupadas = cupoClase.ocupados(clase, request.fecha());
        if (ocupadas >= clase.getCapacidadMaxima()) {
            throw new IllegalStateException("La clase ya alcanzo su capacidad maxima para esa fecha");
        }

        Reserva reserva = new Reserva();
        reserva.setCentro(centroRepository.getReferenceById(centroId));
        reserva.setClase(clase);
        reserva.setAlumno(alumno);
        reserva.setFecha(request.fecha());
        reserva = reservaRepository.save(reserva);

        notificacionService.notificarReservaConfirmada(reserva);
        notificacionService.notificarInstructorAlumnoInscrito(reserva);
        if (ocupadas + 1 == clase.getCapacidadMaxima()) {
            notificacionService.notificarAdminCupoLleno(clase, request.fecha());
        }
        return toDto(reserva);
    }

    /** Hallazgo M9: la fecha debe ser un dia en que la clase se imparte, no pasada, y la clase
     * debe seguir activa. */
    private static void validarFecha(Clase clase, java.time.LocalDate fecha) {
        if (!clase.isActivo()) {
            throw new IllegalStateException("La clase ya no esta activa");
        }
        if (fecha.isBefore(java.time.LocalDate.now())) {
            throw new IllegalStateException("No se puede reservar en una fecha pasada");
        }
        if (CupoClaseService.diaDe(fecha) != clase.getDiaSemana()) {
            throw new IllegalStateException("La clase se imparte los " + clase.getDiaSemana().name().toLowerCase()
                    + "; elige una fecha de ese dia");
        }
    }

    @Transactional
    public ReservaDto cambiarEstado(Usuario actor, Long id, EstadoReserva estado) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Reserva reserva = buscar(id);
        if (!reserva.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Reserva no encontrada");
        }
        return toDto(aplicarEstado(reserva, estado));
    }

    /** El alumno cancela su propia reserva desde su enlace "Mis clases" (ver MisClasesService). */
    @Transactional
    public void cancelarPorAlumno(Reserva reserva) {
        aplicarEstado(reserva, EstadoReserva.CANCELADA);
    }

    private Reserva aplicarEstado(Reserva reserva, EstadoReserva estado) {
        EstadoReserva anterior = reserva.getEstado();
        Clase clase = reserva.getClase();
        // Se checa ANTES de guardar el nuevo estado: si esta reserva es la que hace que
        // ya no este llena, es porque justo antes SI estaba llena (ver misma cuenta que
        // usa crear() para saber cuando avisar que se lleno).
        boolean estabaLlena = reservaRepository.countByClaseIdAndFechaAndEstadoNot(
                clase.getId(), reserva.getFecha(), EstadoReserva.CANCELADA) >= clase.getCapacidadMaxima();
        reserva.setEstado(estado);
        reserva = reservaRepository.save(reserva);
        if (estado == EstadoReserva.CANCELADA && anterior != EstadoReserva.CANCELADA) {
            notificacionService.notificarReservaCancelada(reserva);
            notificacionService.notificarInstructorAlumnoRemovido(reserva);
            if (estabaLlena) {
                notificacionService.notificarAdminCupoDisponible(clase, reserva.getFecha());
            }
        }
        return reserva;
    }

    public Reserva buscar(Long id) {
        return reservaRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
    }

    public ReservaDto toDto(Reserva r) {
        return new ReservaDto(
                r.getId(), r.getClase().getId(), r.getClase().getDisciplina().getNombre(),
                r.getClase().getDiaSemana().name() + " " + r.getClase().getHoraInicio(),
                r.getAlumno().getId(), r.getAlumno().getNombre(), r.getFecha(), r.getEstado().name()
        );
    }
}
