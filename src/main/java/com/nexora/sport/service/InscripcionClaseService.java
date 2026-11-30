package com.nexora.sport.service;

import com.nexora.sport.dto.AusenciaHorarioFijoDto;
import com.nexora.sport.dto.ClaseInscribibleDto;
import com.nexora.sport.dto.InscripcionClaseDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Horarios fijos (ver {@link InscripcionClase}). Se dan de alta desde el expediente del
 * alumno, o en recepcion al pasar lista a una clase en la que no tenia lugar (ver
 * AsistenciaService#registrar con "SIEMPRE").
 */
@Service
public class InscripcionClaseService {

    private final InscripcionClaseRepository inscripcionRepository;
    private final ClaseRepository claseRepository;
    private final AlumnoRepository alumnoRepository;
    private final MembresiaRepository membresiaRepository;
    private final ReservaRepository reservaRepository;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;
    private final MembresiaService membresiaService;
    private final CupoClaseService cupoClase;
    private final BloqueoFilas bloqueoFilas;
    private final AlcanceInstructorService alcanceInstructor;
    private final AusenciaHorarioFijoRepository ausenciaRepository;
    private final CalendarioCentroService calendario;

    public InscripcionClaseService(InscripcionClaseRepository inscripcionRepository, ClaseRepository claseRepository,
                                   AlumnoRepository alumnoRepository, MembresiaRepository membresiaRepository,
                                   ReservaRepository reservaRepository, CentroRepository centroRepository,
                                   TenantScope tenantScope, MembresiaService membresiaService,
                                   CupoClaseService cupoClase, BloqueoFilas bloqueoFilas,
                                   AlcanceInstructorService alcanceInstructor,
                                   AusenciaHorarioFijoRepository ausenciaRepository, CalendarioCentroService calendario) {
        this.ausenciaRepository = ausenciaRepository;
        this.calendario = calendario;
        this.inscripcionRepository = inscripcionRepository;
        this.claseRepository = claseRepository;
        this.alumnoRepository = alumnoRepository;
        this.membresiaRepository = membresiaRepository;
        this.reservaRepository = reservaRepository;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
        this.membresiaService = membresiaService;
        this.cupoClase = cupoClase;
        this.bloqueoFilas = bloqueoFilas;
        this.alcanceInstructor = alcanceInstructor;
    }

    @Transactional(readOnly = true)
    public List<InscripcionClaseDto> listarPorAlumno(Usuario actor, Long alumnoId) {
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        return inscripcionRepository.findByAlumnoIdAndActivaTrue(alumno.getId()).stream()
                .sorted(Comparator.comparing((InscripcionClase i) -> i.getClase().getDiaSemana())
                        .thenComparing(i -> i.getClase().getHoraInicio()))
                .map(this::toDto)
                .toList();
    }

    /** Clases activas del centro cuya disciplina cubre alguna membresia vigente del alumno, con su cupo. */
    @Transactional(readOnly = true)
    public List<ClaseInscribibleDto> clasesParaInscribir(Usuario actor, Long alumnoId) {
        Long centroId = tenantScope.scopeId(actor);
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        List<InscripcionClase> actuales = inscripcionRepository.findByAlumnoIdAndActivaTrue(alumno.getId());
        return claseRepository.findByCentroIdAndActivoTrue(centroId).stream()
                .filter(c -> c.getDisciplina().isActivo() && cubiertaPorMembresia(alumno, c.getDisciplina()))
                .sorted(Comparator.comparing(Clase::getDiaSemana).thenComparing(Clase::getHoraInicio))
                .map(c -> {
                    LocalDate proxima = CupoClaseService.proximaOcurrencia(c.getDiaSemana());
                    long disponibles = cupoClase.disponibles(c, proxima);
                    String bloqueo = null;
                    if (actuales.stream().anyMatch(i -> i.getClase().getId().equals(c.getId()))) bloqueo = "Ya tiene este horario";
                    else if (seCruza(actuales, c)) bloqueo = "Se cruza con otro de sus horarios";
                    else if (disponibles <= 0) bloqueo = "Clase llena";
                    return new ClaseInscribibleDto(c.getId(), c.getDisciplina().getNombre(), c.getDiaSemana().name(),
                            c.getHoraInicio(), c.getHoraFin(), c.getSucursal().getNombre(),
                            c.getInstructor() != null ? c.getInstructor().getNombre() : null,
                            c.getCapacidadMaxima(), disponibles, proxima, bloqueo);
                })
                .toList();
    }

    @Transactional
    public InscripcionClaseDto crear(Usuario actor, Long alumnoId, Long claseId) {
        alcanceInstructor.assertNoEsInstructor(actor);
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        Clase clase = claseRepository.findById(claseId)
                .filter(c -> c.getCentro().getId().equals(alumno.getCentro().getId()) && c.isActivo())
                .orElseThrow(() -> new ResourceNotFoundException("Clase no encontrada"));
        return toDto(inscribir(actor, alumno, clase));
    }

    /**
     * Da de alta el horario fijo validando membresia, que no lo tenga ya, que no se cruce con
     * otro de sus horarios y que haya lugar en las proximas fechas de la clase. Bloquea la
     * clase para que dos altas simultaneas no se lleven el ultimo lugar. Lo usa tambien
     * AsistenciaService (sin el filtro de instructor: ahi ya se valido el permiso de registrar).
     */
    @Transactional
    public InscripcionClase inscribir(Usuario actor, Alumno alumno, Clase clase) {
        bloqueoFilas.bloquear(Clase.class, clase.getId(), "Clase no encontrada");
        String horario = clase.getDisciplina().getNombre() + " " + clase.getDiaSemana().name().toLowerCase() + " " + clase.getHoraInicio();
        if (!cubiertaPorMembresia(alumno, clase.getDisciplina())) {
            throw new IllegalStateException("La membresía de " + alumno.getNombre() + " no incluye "
                    + clase.getDisciplina().getNombre() + ": no se le puede dar ese horario fijo");
        }
        if (inscripcionRepository.findFirstByAlumnoIdAndClaseIdAndActivaTrue(alumno.getId(), clase.getId()).isPresent()) {
            throw new IllegalStateException(alumno.getNombre() + " ya tiene el horario " + horario);
        }
        if (inscripcionRepository.existeCruceHorario(alumno.getId(), clase.getDiaSemana(), clase.getHoraInicio(), clase.getHoraFin(), null)) {
            throw new IllegalStateException("El horario " + horario + " se cruza con otro horario fijo de " + alumno.getNombre());
        }
        // Ocupara lugar en TODAS las fechas: se revisa la proxima y cualquiera que ya tenga reservas.
        // Si en esa fecha ya tenia reserva suelta, ese lugar ya es suyo (la reserva se cancela abajo).
        LocalDate proxima = CupoClaseService.proximaOcurrencia(clase.getDiaSemana());
        List<Reserva> reservasFuturas = reservaRepository.findByClaseIdAndEstadoAndFechaGreaterThanEqual(
                clase.getId(), EstadoReserva.RESERVADA, proxima);
        List<LocalDate> fechas = Stream.concat(Stream.of(proxima), reservasFuturas.stream().map(Reserva::getFecha))
                .distinct().toList();
        for (LocalDate f : fechas) {
            boolean yaTeniaLugar = reservasFuturas.stream()
                    .anyMatch(r -> r.getFecha().equals(f) && r.getAlumno().getId().equals(alumno.getId()));
            if (!yaTeniaLugar && cupoClase.disponibles(clase, f) <= 0) {
                throw new IllegalStateException("No hay lugar en " + horario + " (el " + f + " ya está lleno)");
            }
        }
        InscripcionClase i = new InscripcionClase();
        i.setCentro(centroRepository.getReferenceById(alumno.getCentro().getId()));
        i.setAlumno(alumno);
        i.setClase(clase);
        i.setFechaInicio(LocalDate.now());
        i.setCreadoPor(actor);
        i = inscripcionRepository.save(i);
        // Si tenia reservas sueltas a esta misma clase, su horario fijo ya le aparta el lugar.
        reservaRepository.findByClaseIdAndEstadoAndFechaGreaterThanEqual(clase.getId(), EstadoReserva.RESERVADA, LocalDate.now()).stream()
                .filter(r -> r.getAlumno().getId().equals(alumno.getId()))
                .forEach(r -> { r.setEstado(EstadoReserva.CANCELADA); reservaRepository.save(r); });
        return i;
    }

    @Transactional
    public void cancelar(Usuario actor, Long id) {
        alcanceInstructor.assertNoEsInstructor(actor);
        InscripcionClase i = inscripcionRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(tenantScope.scopeId(actor)) && x.isActiva())
                .orElseThrow(() -> new ResourceNotFoundException("Horario no encontrado"));
        cancelarInterna(actor, i);
    }

    @Transactional
    public void cancelarInterna(Usuario actor, InscripcionClase i) {
        i.setActiva(false);
        i.setCanceladaEn(LocalDateTime.now());
        i.setCanceladaPor(actor);
        inscripcionRepository.save(i);
    }

    /**
     * El alumno avisa que no ira a su horario fijo en una fecha: su lugar de ese dia queda libre
     * para otros (y no se le cuenta falta). Solo fechas en que cae la clase, de hoy en adelante,
     * antes de que empiece y en dias habiles del centro.
     */
    @Transactional
    public AusenciaHorarioFijoDto avisarAusencia(Usuario actor, Long inscripcionId, LocalDate fecha, String motivo) {
        alcanceInstructor.assertNoEsInstructor(actor);
        InscripcionClase i = inscripcionActivaDelCentro(actor, inscripcionId);
        return toDto(registrarAviso(i, fecha, motivo, actor));
    }

    /** Valida y guarda el aviso. `registradoPor` es null cuando lo hace el propio alumno desde "Mis clases". */
    @Transactional
    public AusenciaHorarioFijo registrarAviso(InscripcionClase i, LocalDate fecha, String motivo, Usuario registradoPor) {
        Clase c = i.getClase();
        LocalDate hoy = LocalDate.now();
        if (fecha.isBefore(hoy)) throw new IllegalStateException("Solo se puede avisar de hoy en adelante");
        if (CupoClaseService.diaDe(fecha) != c.getDiaSemana()) {
            throw new IllegalStateException("La clase de " + c.getDisciplina().getNombre() + " es los "
                    + c.getDiaSemana().name().toLowerCase() + ", no el " + fecha);
        }
        if (fecha.equals(hoy) && !java.time.LocalTime.now().isBefore(c.getHoraInicio())) {
            throw new IllegalStateException("La clase de hoy ya empezó: ya no se puede avisar la ausencia");
        }
        if (!calendario.esDiaHabil(i.getCentro(), fecha)) {
            throw new IllegalStateException("El " + fecha + " el centro no abre: no hace falta avisar");
        }
        if (!i.isActiva()) throw new IllegalStateException("Ese horario ya no está activo");
        if (ausenciaRepository.existsByInscripcionIdAndFecha(i.getId(), fecha)) {
            throw new IllegalStateException("Ya hay un aviso para el " + fecha);
        }
        AusenciaHorarioFijo x = new AusenciaHorarioFijo();
        x.setInscripcion(i);
        x.setFecha(fecha);
        x.setTipo(TipoAusenciaHorario.AVISO);
        x.setMotivo(motivo != null && !motivo.isBlank() ? motivo.trim() : null);
        x.setRegistradoPor(registradoPor);
        return ausenciaRepository.save(x);
    }

    /** Siempre si viene: quita un aviso de hoy en adelante, solo si su lugar de ese dia sigue libre. */
    @Transactional
    public void quitarAviso(Usuario actor, Long ausenciaId) {
        alcanceInstructor.assertNoEsInstructor(actor);
        AusenciaHorarioFijo x = ausenciaRepository.findById(ausenciaId)
                .filter(a -> a.getInscripcion().getCentro().getId().equals(tenantScope.scopeId(actor)))
                .orElseThrow(() -> new ResourceNotFoundException("Aviso no encontrado"));
        quitarAvisoValidado(x);
    }

    /** Solo avisos de hoy en adelante; vuelve a ocupar su lugar si sigue libre (ver #retomarLugar). */
    @Transactional
    public void quitarAvisoValidado(AusenciaHorarioFijo x) {
        if (x.getTipo() != TipoAusenciaHorario.AVISO || x.getFecha().isBefore(LocalDate.now())) {
            throw new IllegalStateException("Solo se pueden quitar avisos de hoy en adelante");
        }
        retomarLugar(x);
    }

    /** Borra el aviso (el alumno vuelve a ocupar su lugar ese dia) si queda cupo; si no, falla. */
    @Transactional
    public void retomarLugar(AusenciaHorarioFijo aviso) {
        Clase c = aviso.getInscripcion().getClase();
        bloqueoFilas.bloquear(Clase.class, c.getId(), "Clase no encontrada");
        if (cupoClase.disponibles(c, aviso.getFecha()) <= 0) {
            throw new IllegalStateException("Avisó que no venía el " + aviso.getFecha()
                    + " y su lugar ya lo ocupó alguien más: la clase está llena");
        }
        ausenciaRepository.delete(aviso);
        ausenciaRepository.flush();
    }

    /** Avisos y faltas del alumno de los ultimos 60 dias en adelante. */
    @Transactional(readOnly = true)
    public List<AusenciaHorarioFijoDto> listarAusencias(Usuario actor, Long alumnoId) {
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        return ausenciaRepository.deAlumnoDesde(alumno.getId(), LocalDate.now().minusDays(60)).stream().map(this::toDto).toList();
    }

    public AusenciaHorarioFijoDto toDto(AusenciaHorarioFijo x) {
        Clase c = x.getInscripcion().getClase();
        return new AusenciaHorarioFijoDto(x.getId(), x.getInscripcion().getId(), c.getDisciplina().getNombre(), c.getHoraInicio(),
                x.getFecha(), x.getTipo().name(), x.getMotivo(),
                x.getTipo() == TipoAusenciaHorario.AVISO && !x.getFecha().isBefore(LocalDate.now()));
    }

    public InscripcionClaseDto toDto(InscripcionClase i) {
        Clase c = i.getClase();
        return new InscripcionClaseDto(i.getId(), c.getId(), c.getDisciplina().getNombre(), c.getDiaSemana().name(),
                c.getHoraInicio(), c.getHoraFin(), c.getSucursal().getNombre(),
                c.getInstructor() != null ? c.getInstructor().getNombre() : null,
                i.getFechaInicio(), cubiertaPorMembresia(i.getAlumno(), c.getDisciplina()),
                ausenciaRepository.countByInscripcionIdAndTipoAndFechaGreaterThanEqual(
                        i.getId(), TipoAusenciaHorario.FALTA, LocalDate.now().minusDays(30)));
    }

    private InscripcionClase inscripcionActivaDelCentro(Usuario actor, Long id) {
        return inscripcionRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(tenantScope.scopeId(actor)) && x.isActiva())
                .orElseThrow(() -> new ResourceNotFoundException("Horario no encontrado"));
    }

    /** Tiene una membresia ACTIVA/PENDIENTE no vencida que cubre la disciplina (misma regla que countOcupando). */
    private boolean cubiertaPorMembresia(Alumno alumno, Disciplina disciplina) {
        LocalDate hoy = LocalDate.now();
        return membresiaRepository.findVigentesPorAlumnoOrdenadas(alumno.getId()).stream()
                .filter(m -> m.getEstado() == EstadoMembresia.ACTIVA || m.getEstado() == EstadoMembresia.PENDIENTE)
                .filter(m -> m.getFechaFin() == null || !m.getFechaFin().isBefore(hoy))
                .anyMatch(m -> membresiaService.cubreDisciplina(m, disciplina));
    }

    private static boolean seCruza(List<InscripcionClase> actuales, Clase c) {
        return actuales.stream().map(InscripcionClase::getClase)
                .anyMatch(o -> o.getDiaSemana() == c.getDiaSemana()
                        && o.getHoraInicio().isBefore(c.getHoraFin()) && o.getHoraFin().isAfter(c.getHoraInicio()));
    }

    private Alumno alumnoDelCentro(Usuario actor, Long alumnoId) {
        Long centroId = tenantScope.scopeId(actor);
        return alumnoRepository.findById(alumnoId)
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centroId) && a.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
    }
}
