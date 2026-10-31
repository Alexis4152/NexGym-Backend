package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MovimientoFinancieroRequest(
        @NotNull Long categoriaId,
        @NotNull @Positive @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal monto,
        String metodoPago,
        @Size(max = 300) String descripcion,
        LocalDate fecha,
        Long alumnoId,
        Long proveedorId
) {}
