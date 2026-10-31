package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.List;

public record ApartadoConfirmRequest(
        Integer horasVigencia,
        List<DescuentoItem> descuentos
) {
    public record DescuentoItem(@NotNull Long articuloId, @NotNull @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuento) {}
}
