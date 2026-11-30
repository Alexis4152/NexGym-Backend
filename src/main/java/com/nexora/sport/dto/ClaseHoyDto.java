package com.nexora.sport.dto;

import java.time.LocalTime;

/**
 * Clase de hoy para "Pasar lista por clase".
 *
 * @param estado     PROXIMA | EN_CURSO | TERMINADA
 * @param apartados  lugares ocupados hoy (horarios fijos vigentes + reservas).
 * @param avisos     alumnos con horario fijo que avisaron que hoy no vienen.
 */
public record ClaseHoyDto(
        Long claseId,
        String disciplinaNombre,
        LocalTime horaInicio,
        LocalTime horaFin,
        String sucursalNombre,
        String instructorNombre,
        int capacidad,
        long apartados,
        long asistieron,
        long avisos,
        String estado,
        /** El centro no abre hoy (dia inhabil registrado). */
        boolean diaInhabil
) {}
