package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Corre una vez al dia: por cada clase de los ultimos dias habiles, a cada alumno que tenia ahi
 * su horario fijo con lugar apartado (ver InscripcionClaseRepository#findOcupando: ya excluye a
 * quien aviso) y no paso lista, se le registra una FALTA. Revisa varios dias hacia atras por si
 * el servidor estuvo apagado; no duplica (unique inscripcion + fecha).
 */
@Component
public class FaltasHorarioFijoJob {

    private static final Logger log = LoggerFactory.getLogger(FaltasHorarioFijoJob.class);
    private static final int DIAS_HACIA_ATRAS = 3;

    private final CentroRepository centroRepository;
    private final ClaseRepository claseRepository;
    private final InscripcionClaseRepository inscripcionRepository;
    private final AusenciaHorarioFijoRepository ausenciaRepository;
    private final AsistenciaRepository asistenciaRepository;
    private final CalendarioCentroService calendario;

    public FaltasHorarioFijoJob(CentroRepository centroRepository, ClaseRepository claseRepository,
                                InscripcionClaseRepository inscripcionRepository, AusenciaHorarioFijoRepository ausenciaRepository,
                                AsistenciaRepository asistenciaRepository, CalendarioCentroService calendario) {
        this.centroRepository = centroRepository;
        this.claseRepository = claseRepository;
        this.inscripcionRepository = inscripcionRepository;
        this.ausenciaRepository = ausenciaRepository;
        this.asistenciaRepository = asistenciaRepository;
        this.calendario = calendario;
    }

    @Scheduled(cron = "${app.jobs.faltas-horario-fijo-cron:0 20 0 * * *}")
    @Transactional
    public void registrarFaltas() {
        LocalDate hoy = LocalDate.now();
        int total = 0;
        for (Centro centro : centroRepository.findAll()) {
            if (!centro.isActivo()) continue;
            for (int d = DIAS_HACIA_ATRAS; d >= 1; d--) {
                total += registrarFaltas(centro, hoy.minusDays(d));
            }
        }
        if (total > 0) log.info("Faltas de horario fijo registradas: {}", total);
    }

    /** Faltas de un centro en una fecha ya pasada. */
    @Transactional
    public int registrarFaltas(Centro centro, LocalDate fecha) {
        if (!calendario.esDiaHabil(centro, fecha)) return 0;
        DiaSemana dia = CupoClaseService.diaDe(fecha);
        int n = 0;
        for (Clase c : claseRepository.findByCentroIdAndActivoTrue(centro.getId())) {
            if (c.getDiaSemana() != dia) continue;
            LocalDateTime finClase = LocalDateTime.of(fecha, c.getHoraFin());
            for (InscripcionClase i : inscripcionRepository.findOcupando(c.getId(), fecha)) {
                // Si se inscribio despues de que termino esa clase, no le tocaba.
                if (!i.getCreatedAt().isBefore(finClase)) continue;
                if (ausenciaRepository.existsByInscripcionIdAndFecha(i.getId(), fecha)) continue;
                boolean asistio = asistenciaRepository.findByAlumnoIdAndFecha(i.getAlumno().getId(), fecha).stream()
                        .anyMatch(a -> a.getClase() != null && a.getClase().getId().equals(c.getId()));
                if (asistio) continue;
                AusenciaHorarioFijo falta = new AusenciaHorarioFijo();
                falta.setInscripcion(i);
                falta.setFecha(fecha);
                falta.setTipo(TipoAusenciaHorario.FALTA);
                ausenciaRepository.save(falta);
                n++;
            }
        }
        return n;
    }
}
