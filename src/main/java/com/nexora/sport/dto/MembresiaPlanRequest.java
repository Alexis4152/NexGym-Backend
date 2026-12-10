package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

public record MembresiaPlanRequest(
        @NotBlank @Size(max = 100) String nombre,
        @NotNull String tipoPlan,
        Integer duracionCantidad,
        String duracionUnidad,
        Integer numeroClasesIncluidas,
        @NotNull @Positive @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal precio,
        boolean accesoCompleto,
        Integer maxDisciplinasSeleccionables,
        boolean permiteAbonos,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoMinimoAbono,
        Integer limiteAlumnos,
        Set<Long> disciplinaIds,
        /** Topes de descuento (ver TopeDescuento). Solo quien tiene DESCUENTOS_CONFIGURAR puede cambiarlos. */
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuentoMaximoMonto,
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) BigDecimal descuentoMaximoPorcentaje,
        /** Tipo de acceso del plan: POR_CLASES, ACCESO_LIBRE o AMBAS (null = AMBAS). */
        String tipoAcceso,
        /** Horario del acceso libre: null/true = 24 horas; false = de apertura a cierre. */
        Boolean accesoLibre24h,
        java.time.LocalTime accesoLibreApertura,
        java.time.LocalTime accesoLibreCierre,
        /** Price lock: congela el precio al contratar (null = false) por congelacionMeses (null = 12). */
        Boolean precioCongelable,
        @Positive @Max(60) Integer congelacionMeses,
        /** Ventana de promocion para altas nuevas (ambas opcionales). */
        LocalDate disponibleDesde,
        LocalDate disponibleHasta
) {}
