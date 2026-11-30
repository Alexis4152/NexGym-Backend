package com.nexora.sport.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record AvisoAusenciaRequest(
        @NotNull(message = "Indica la fecha en que no vendrá") LocalDate fecha,
        @Size(max = 300) String motivo
) {}
