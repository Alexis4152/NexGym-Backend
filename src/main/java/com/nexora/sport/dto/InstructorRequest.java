package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record InstructorRequest(
        @NotBlank @Size(max = 150) String nombre,
        @Size(max = 30) String telefono,
        /** Correo de ACCESO y unico correo del instructor: es su usuario de login. Al guardar se
         * crea/sincroniza la cuenta ligada a la ficha (ver InstructorService#vincularCuenta). */
        @NotBlank(message = "El correo de acceso es obligatorio")
        @Email(message = "Captura un correo valido") @Size(max = 150) String email,
        @Size(max = 200) String especialidad,
        @NotEmpty(message = "Selecciona al menos una disciplina") Set<Long> disciplinaIds,
        /** Sucursales donde esta disponible para dar clases. Null/vacio = todas (no rompe
         * a los instructores existentes al desplegar esto). */
        Set<Long> sucursalIds
) {}
