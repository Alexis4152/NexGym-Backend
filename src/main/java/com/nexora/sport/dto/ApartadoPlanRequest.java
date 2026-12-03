package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

/** Datos del cliente obligatorios al apartar un plan (a diferencia del apartado de
 * productos, aqui el correo tambien es requerido: seccion 41 del encargo). */
public record ApartadoPlanRequest(
        @NotNull Long planId,
        @NotBlank @Size(max = 150) String clienteNombre,
        @NotBlank @Pattern(regexp = "\\d{10}", message = "El telefono debe tener 10 digitos") String clienteTelefono,
        @NotBlank @Email @Size(max = 150) String clienteEmail,
        @Size(max = 500) String notas,
        /** Acepta el aviso de validar horarios en recepcion; obligatorio si ya tiene otra membresia vigente o apartada. */
        Boolean aceptaAvisoCruce,
        /** TARJETA o TRANSFERENCIA. */
        @NotBlank(message = "Elige cómo pagarás el anticipo") String metodoAnticipo
) {}
