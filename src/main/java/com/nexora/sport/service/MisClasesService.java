package com.nexora.sport.service;

import com.nexora.sport.dto.publico.MisClasesDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Enlace personal "Mis clases" (/mis-clases/{token}): el alumno, sin cuenta, ve sus horarios
 * fijos y reservas y libera su lugar (aviso de ausencia o cancelar reserva). El token es la
 * unica credencial (ver Alumno#tokenMisClases); recepcion lo comparte y lo puede regenerar.
 */
@Service
public class MisClasesService {

    /** Cuantas fechas proximas de cada horario fijo se le muestran para avisar. */
    private static final int FECHAS_POR_HORARIO = 4;

    private final AlumnoRepository alumnoRepository;
    private final InscripcionClaseRepository inscripcionRepository;
    private final AusenciaHorarioFijoRepository ausenciaRepository;
    private final ReservaRepository reservaRepository;
    private final InscripcionClaseService inscripcionService;
    private final ReservaService reservaService;
    private final CalendarioCentroService calendario;
    private final TenantScope tenantScope;
    private final EnlaceMisClases enlace;

    public MisClasesService(AlumnoRepository alumnoRepository, InscripcionClaseRepository inscripcionRepository,
                            AusenciaHorarioFijoRepository ausenciaRepository, ReservaRepository reservaRepository,
                            InscripcionClaseService inscripcionService, ReservaService reservaService,
                            CalendarioCentroService calendario, TenantScope tenantScope, EnlaceMisClases enlace) {
        this.alumnoRepository = alumnoRepository;
        this.inscripcionRepository = inscripcionRepository;
        this.ausenciaRepository = ausenciaRepository;
        this.reservaRepository = reservaRepository;
        this.inscripcionService = inscripcionService;
        this.reservaService = reservaService;
        this.calendario = calendario;
        this.tenantScope = tenantScope;
        this.enlace = enlace;
    }

    @Transactional(readOnly = true)
    public MisClasesDto ver(String token) {
        Alumno alumno = alumnoDelToken(token);
        Centro centro = alumno.getCentro();
        LocalDate hoy = LocalDate.now();
        LocalTime ahora = LocalTime.now();

        List<MisClasesDto.Horario> horarios = inscripcionRepository.findByAlumnoIdAndActivaTrue(alumno.getId()).stream()
                .filter(i -> i.getClase().isActivo())
                .sorted(Comparator.comparing((InscripcionClase i) -> i.getClase().getDiaSemana())
                        .thenComparing(i -> i.getClase().getHoraInicio()))
                .map(i -> {
                    Clase c = i.getClase();
                    LocalDate primera = CupoClaseService.proximaOcurrencia(c.getDiaSemana());
                    Map<LocalDate, AusenciaHorarioFijo> avisos = ausenciaRepository.deAlumnoDesde(alumno.getId(), hoy).stream()
                            .filter(x -> x.getInscripcion().getId().equals(i.getId()) && x.getTipo() == TipoAusenciaHorario.AVISO)
                            .collect(Collectors.toMap(AusenciaHorarioFijo::getFecha, Function.identity(), (a, b) -> a));
                    List<MisClasesDto.Fecha> fechas = java.util.stream.Stream.iterate(primera, f -> f.plusWeeks(1))
                            .limit(FECHAS_POR_HORARIO)
                            .map(f -> {
                                AusenciaHorarioFijo aviso = avisos.get(f);
                                String nota = null;
                                if (!calendario.esDiaHabil(centro, f)) nota = "El centro no abre ese día";
                                else if (f.equals(hoy) && !ahora.isBefore(c.getHoraInicio())) nota = "La clase ya empezó";
                                return new MisClasesDto.Fecha(f, aviso != null ? aviso.getId() : null,
                                        aviso == null && nota == null, nota);
                            })
                            .toList();
                    return new MisClasesDto.Horario(i.getId(), c.getDisciplina().getNombre(), c.getDiaSemana().name(),
                            c.getHoraInicio(), c.getHoraFin(), c.getSucursal().getNombre(),
                            inscripcionService.toDto(i).lugarApartado(), fechas);
                })
                .toList();

        List<MisClasesDto.ReservaItem> reservas = reservaRepository
                .findByAlumnoIdAndEstadoAndFechaGreaterThanEqualOrderByFechaAsc(alumno.getId(), EstadoReserva.RESERVADA, hoy).stream()
                .map(r -> new MisClasesDto.ReservaItem(r.getId(), r.getClase().getDisciplina().getNombre(), r.getFecha(),
                        r.getClase().getHoraInicio(), r.getClase().getSucursal().getNombre(), !yaEmpezo(r, hoy, ahora)))
                .toList();

        return new MisClasesDto(primerNombre(alumno.getNombre()), centro.getNombre(), centro.getLogoUrl(), centro.getColorPrimario(),
                horarios, reservas);
    }

    @Transactional
    public void avisar(String token, Long inscripcionId, LocalDate fecha, String motivo) {
        Alumno alumno = alumnoDelToken(token);
        InscripcionClase i = inscripcionRepository.findById(inscripcionId)
                .filter(x -> x.getAlumno().getId().equals(alumno.getId()) && x.isActiva())
                .orElseThrow(() -> new ResourceNotFoundException("Horario no encontrado"));
        inscripcionService.registrarAviso(i, fecha, motivo, null);
    }

    @Transactional
    public void quitarAviso(String token, Long avisoId) {
        Alumno alumno = alumnoDelToken(token);
        AusenciaHorarioFijo x = ausenciaRepository.findById(avisoId)
                .filter(a -> a.getInscripcion().getAlumno().getId().equals(alumno.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Aviso no encontrado"));
        inscripcionService.quitarAvisoValidado(x);
    }

    @Transactional
    public void cancelarReserva(String token, Long reservaId) {
        Alumno alumno = alumnoDelToken(token);
        Reserva r = reservaRepository.findById(reservaId)
                .filter(x -> x.getAlumno().getId().equals(alumno.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada"));
        if (r.getEstado() != EstadoReserva.RESERVADA) throw new IllegalStateException("Esa reserva ya no está activa");
        if (yaEmpezo(r, LocalDate.now(), LocalTime.now())) throw new IllegalStateException("La clase ya empezó: ya no se puede cancelar");
        reservaService.cancelarPorAlumno(r);
    }

    /** El enlace para que recepcion lo comparta (lo genera si el alumno aun no tiene). */
    @Transactional
    public String enlaceDe(Usuario actor, Long alumnoId) {
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        if (alumno.getTokenMisClases() == null) {
            alumno.setTokenMisClases(UUID.randomUUID().toString());
            alumnoRepository.save(alumno);
        }
        return enlace.de(alumno);
    }

    /** Si el enlace se compartio por error: el anterior deja de servir de inmediato. */
    @Transactional
    public String regenerar(Usuario actor, Long alumnoId) {
        Alumno alumno = alumnoDelCentro(actor, alumnoId);
        alumno.setTokenMisClases(UUID.randomUUID().toString());
        alumnoRepository.save(alumno);
        return enlace.de(alumno);
    }

    private static boolean yaEmpezo(Reserva r, LocalDate hoy, LocalTime ahora) {
        return r.getFecha().equals(hoy) && !ahora.isBefore(r.getClase().getHoraInicio());
    }

    /** Solo el primer nombre: la pagina la puede ver quien tenga el enlace. */
    private static String primerNombre(String nombre) {
        return nombre == null ? "" : nombre.trim().split("\\s+")[0];
    }

    private Alumno alumnoDelToken(String token) {
        return alumnoRepository.findByTokenMisClasesAndDeletedAtIsNull(token)
                .filter(a -> a.getCentro() != null && a.getCentro().isActivo())
                .orElseThrow(() -> new ResourceNotFoundException("Este enlace ya no es válido. Pide en recepción uno nuevo."));
    }

    private Alumno alumnoDelCentro(Usuario actor, Long alumnoId) {
        Long centroId = tenantScope.scopeId(actor);
        return alumnoRepository.findById(alumnoId)
                .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centroId) && a.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Alumno no encontrado"));
    }
}
