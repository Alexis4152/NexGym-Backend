package com.nexora.sport.dto;

import jakarta.validation.Valid;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CompraRequest(
        @NotNull Long proveedorId,
        String estado,
        LocalDate fechaPlaneada,
        @Size(max = 500) String notas,
        @NotEmpty @Valid List<ItemRequest> items
) {
    public record ItemRequest(Long articuloId, @NotNull @Size(max = 200) String descripcion, @Positive int cantidad, @NotNull @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal costoUnitario) {}
}
