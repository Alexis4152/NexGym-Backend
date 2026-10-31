package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;

public record RechazarMovimientoRequest(@NotBlank @Size(max = 300) String motivo) {}
