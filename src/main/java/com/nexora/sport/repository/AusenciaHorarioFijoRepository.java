package com.nexora.sport.repository;

import com.nexora.sport.model.AusenciaHorarioFijo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AusenciaHorarioFijoRepository extends JpaRepository<AusenciaHorarioFijo, Long> {

    Optional<AusenciaHorarioFijo> findByInscripcionIdAndFecha(Long inscripcionId, LocalDate fecha);

    boolean existsByInscripcionIdAndFecha(Long inscripcionId, LocalDate fecha);

    /** Avisos y faltas del alumno desde una fecha (todas sus inscripciones, activas o no). */
    @Query("select x from AusenciaHorarioFijo x where x.inscripcion.alumno.id = :alumnoId and x.fecha >= :desde " +
           "order by x.fecha desc")
    List<AusenciaHorarioFijo> deAlumnoDesde(@Param("alumnoId") Long alumnoId, @Param("desde") LocalDate desde);

    long countByInscripcionIdAndTipoAndFechaGreaterThanEqual(Long inscripcionId, com.nexora.sport.model.TipoAusenciaHorario tipo, LocalDate desde);
}
