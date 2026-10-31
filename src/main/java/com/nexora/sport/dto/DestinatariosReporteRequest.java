package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.Size;

import java.util.List;

public record DestinatariosReporteRequest(
        Boolean alDueno,
        List<Long> usuarioIds,
        @Size(max = 10, message = "Máximo 10 correos adicionales") List<@Email(message = "Hay un correo no valido") @Size(max = 150, message = "Un correo no puede tener mas de 150 caracteres") String> emails
) {}
