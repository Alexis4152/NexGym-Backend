package com.nexora.sport.repository;

import com.nexora.sport.model.DiaSemana;
import com.nexora.sport.model.InscripcionClase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface InscripcionClaseRepository extends JpaRepository<InscripcionClase, Long> {

    /**
     * Horarios fijos que ocupan lugar en una fecha: inscripciones activas que ya empezaron, cuyo
     * alumno sigue teniendo una membresia ACTIVA/PENDIENTE vigente en esa fecha que cubra la
     * disciplina de la clase (misma regla que InicioMembresiaService#disciplinasPermitidas), y
     * que NO avisaron que faltarian ese dia (ver AusenciaHorarioFijo). Asi, cuando la membresia
     * vence o se cancela, o el alumno avisa, el lugar se libera solo.
     */
    String OCUPANDO = "from InscripcionClase i where i.clase.id = :claseId and i.activa = true " +
            "and i.fechaInicio <= :fecha " +
            "and not exists (select 1 from AusenciaHorarioFijo x where x.inscripcion = i and x.fecha = :fecha " +
            "  and x.tipo = com.nexora.sport.model.TipoAusenciaHorario.AVISO) " +
            "and exists (select 1 from Membresia m where m.alumno = i.alumno " +
            "  and m.estado in (com.nexora.sport.model.EstadoMembresia.ACTIVA, com.nexora.sport.model.EstadoMembresia.PENDIENTE) " +
            "  and (m.fechaFin is null or m.fechaFin >= :fecha) " +
            "  and (m.plan.accesoCompleto = true " +
            "       or exists (select 1 from m.disciplinas d where d = i.clase.disciplina) " +
            "       or (m.disciplinas is empty and (m.plan.disciplinas is empty " +
            "           or exists (select 1 from m.plan.disciplinas pd where pd = i.clase.disciplina)))))";

    @Query("select count(i) " + OCUPANDO)
    long countOcupando(@Param("claseId") Long claseId, @Param("fecha") LocalDate fecha);

    @Query("select i " + OCUPANDO)
    List<InscripcionClase> findOcupando(@Param("claseId") Long claseId, @Param("fecha") LocalDate fecha);

    List<InscripcionClase> findByAlumnoIdAndActivaTrue(Long alumnoId);

    List<InscripcionClase> findByClaseIdAndActivaTrue(Long claseId);

    List<InscripcionClase> findByCentroIdAndActivaTrue(Long centroId);

    Optional<InscripcionClase> findFirstByAlumnoIdAndClaseIdAndActivaTrue(Long alumnoId, Long claseId);

    /** Otro horario fijo del alumno el mismo dia de la semana que se cruza en horas (sin contar `excluirClaseId`). */
    @Query("select case when count(i) > 0 then true else false end from InscripcionClase i " +
           "where i.alumno.id = :alumnoId and i.activa = true and i.clase.diaSemana = :dia " +
           "and i.clase.horaInicio < :horaFin and i.clase.horaFin > :horaInicio " +
           "and (cast(:excluirClaseId as long) is null or i.clase.id <> :excluirClaseId)")
    boolean existeCruceHorario(@Param("alumnoId") Long alumnoId, @Param("dia") DiaSemana dia,
                               @Param("horaInicio") LocalTime horaInicio, @Param("horaFin") LocalTime horaFin,
                               @Param("excluirClaseId") Long excluirClaseId);
}
