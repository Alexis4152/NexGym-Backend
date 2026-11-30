package com.nexora.sport.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AnularAsistenciaRequest(
        @NotBlank(message = "Indica por qué se anula") @Size(max = 300) String motivo
) {}
