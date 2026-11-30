package com.nexora.sport.dto;

import java.time.LocalDate;
import java.time.LocalTime;

public record AsistenciaDto(
        Long id,
        Long alumnoId,
        String alumnoNombre,
        Long disciplinaId,
        String disciplinaNombre,
        Long claseId,
        LocalDate fecha,
        LocalTime hora,
        /** Horario de la clase ("07:00-08:30"); null en acceso libre. */
        String claseHorario,
        String membresiaNombre,
        /** Clases que le quedaron despues de esta asistencia (null = sin limite). */
        Integer clasesRestantes,
        /** Con que lugar entro a la clase: HORARIO_FIJO, NUEVO_HORARIO_FIJO, RESERVA, SOLO_HOY; null en acceso libre. */
        String lugar,
        /** Solo las de hoy se pueden anular. */
        boolean anulable,
        /** Si esta asistencia arranco la vigencia de la membresia: el aviso para quien quiera anularla (no se revierte). */
        String avisoInicioMembresia
) {}
