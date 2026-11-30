package com.nexora.sport.dto;

import jakarta.validation.constraints.NotNull;

public record InscripcionClaseRequest(
        @NotNull Long alumnoId,
        @NotNull Long claseId
) {}
