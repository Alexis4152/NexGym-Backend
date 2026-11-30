package com.nexora.sport.dto;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Aviso de ausencia o falta en un horario fijo.
 *
 * @param tipo     AVISO | FALTA
 * @param quitable un aviso de hoy en adelante se puede quitar (si su lugar sigue libre).
 */
public record AusenciaHorarioFijoDto(
        Long id,
        Long inscripcionId,
        String disciplinaNombre,
        LocalTime horaInicio,
        LocalDate fecha,
        String tipo,
        String motivo,
        boolean quitable
) {}
