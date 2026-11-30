package com.nexora.sport.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Clase a la que el alumno podria inscribirse como horario fijo (su membresia cubre la disciplina).
 *
 * @param disponibles lugares libres en su proxima fecha.
 * @param bloqueo     por que no se puede (ya inscrito, llena, se cruza con otro horario); null = se puede.
 */
public record ClaseInscribibleDto(
        Long claseId,
        String disciplinaNombre,
        String diaSemana,
        LocalTime horaInicio,
        LocalTime horaFin,
        String sucursalNombre,
        String instructorNombre,
        int capacidad,
        long disponibles,
        LocalDate proximaFecha,
        String bloqueo
) {}
