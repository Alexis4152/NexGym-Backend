package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

public record MembresiaPlanDto(
        Long id,
        String nombre,
        String tipoPlan,
        Integer duracionCantidad,
        String duracionUnidad,
        Integer numeroClasesIncluidas,
        BigDecimal precio,
        boolean accesoCompleto,
        Integer maxDisciplinasSeleccionables,
        boolean permiteAbonos,
        BigDecimal montoMinimoAbono,
        Integer limiteAlumnos,
        long inscritosActuales,
        /** Null cuando el plan no tiene limite (cupo ilimitado); nunca negativo. */
        Integer cupoDisponible,
        boolean activo,
        Set<Long> disciplinaIds,
        Set<String> disciplinaNombres,
        BigDecimal descuentoMaximoMonto,
        BigDecimal descuentoMaximoPorcentaje,
        /** Imagen opcional del plan (null si no tiene). */
        String imagenUrl,
        /** Tipo de acceso del plan: POR_CLASES, ACCESO_LIBRE o AMBAS. */
        String tipoAcceso,
        boolean accesoLibre24h,
        LocalTime accesoLibreApertura,
        LocalTime accesoLibreCierre,
        /** "24 horas" o "06:00 a 22:00" (solo tiene sentido si da acceso libre). */
        String horarioAccesoLibre,
        /** Price lock: conserva el precio al contratar durante congelacionMeses. */
        boolean precioCongelable,
        Integer congelacionMeses,
        /** Ventana de promocion para altas nuevas (null = siempre disponible). */
        LocalDate disponibleDesde,
        LocalDate disponibleHasta
) {}
