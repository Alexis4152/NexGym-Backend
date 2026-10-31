package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;

public record ProveedorRequest(
        @NotBlank @Size(max = 150) String nombre, @Size(max = 150) String contacto, @Size(max = 30) String telefono, @Email @Size(max = 150) String email, @Size(max = 500) String notas
) {}
