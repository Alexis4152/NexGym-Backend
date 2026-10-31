package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CategoriaMovimientoRequest(@NotBlank @Size(max = 100) String nombre, @NotNull String tipo) {}
