package com.nexora.sport.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Horario fijo de un alumno.
 *
 * @param lugarApartado false si ya no tiene una membresia vigente que cubra la disciplina:
 *                      la inscripcion sigue, pero no ocupa ni le asegura lugar.
 */
public record InscripcionClaseDto(
        Long id,
        Long claseId,
        String disciplinaNombre,
        String diaSemana,
        LocalTime horaInicio,
        LocalTime horaFin,
        String sucursalNombre,
        String instructorNombre,
        LocalDate fechaInicio,
        boolean lugarApartado,
        /** Faltas sin aviso en los ultimos 30 dias. */
        long faltasUltimos30Dias
) {}
