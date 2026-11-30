package com.nexora.sport.dto.publico;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record AvisoMisClasesRequest(
        @NotNull Long inscripcionId,
        @NotNull(message = "Indica la fecha") LocalDate fecha,
        @Size(max = 300) String motivo
) {}
