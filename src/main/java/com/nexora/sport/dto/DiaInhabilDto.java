package com.nexora.sport.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record DiaInhabilDto(
        Long id,
        @NotNull(message = "Indica la fecha") LocalDate fecha,
        @Size(max = 120) String descripcion
) {}
