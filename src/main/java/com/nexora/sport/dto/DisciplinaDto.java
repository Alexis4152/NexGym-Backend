package com.nexora.sport.dto;

public record DisciplinaDto(
        Long id,
        String nombre,
        String descripcion,
        String icono,
        String color,
        String modalidad,
        Integer limiteAlumnos,
        boolean requiereInstalacion,
        boolean activo,
        boolean accesoLibre24h,
        java.time.LocalTime accesoLibreApertura,
        java.time.LocalTime accesoLibreCierre,
        /** "24 horas" o "06:00 a 22:00" (solo tiene sentido con acceso libre). */
        String horarioAccesoLibre
) {}
