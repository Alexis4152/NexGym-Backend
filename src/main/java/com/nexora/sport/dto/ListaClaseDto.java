package com.nexora.sport.dto;

import java.time.LocalTime;
import java.util.List;

/** Lista de una clase de hoy: quien deberia venir (horario fijo, reserva) y quien ya paso lista. */
public record ListaClaseDto(
        ClaseHoyDto clase,
        List<Alumno> alumnos
) {
    /**
     * @param lugar        HORARIO_FIJO | RESERVA | SOLO_HOY | NUEVO_HORARIO_FIJO
     * @param estado       ASISTIO | AVISO | PENDIENTE
     * @param lugarApartado false si tiene el horario fijo pero su membresia ya no cubre la clase.
     */
    public record Alumno(
            Long alumnoId,
            String nombre,
            String fotoUrl,
            String lugar,
            String estado,
            Long asistenciaId,
            LocalTime horaAsistencia,
            String avisoMotivo,
            boolean lugarApartado,
            long faltasUltimos30Dias
    ) {}
}
