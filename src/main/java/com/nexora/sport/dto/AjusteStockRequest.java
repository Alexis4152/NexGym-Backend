package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotNull;

public record AjusteStockRequest(
        @NotNull Integer delta,
        @Size(max = 300) String razon
) {}
