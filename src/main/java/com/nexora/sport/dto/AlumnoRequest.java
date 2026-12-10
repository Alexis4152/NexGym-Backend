package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.Set;

public record AlumnoRequest(
        @NotBlank @Size(max = 150) String nombre,
        LocalDate fechaNacimiento,
        @Size(max = 30) String telefono,
        @Email @Size(max = 150) String email,
        @Size(max = 150) String contactoEmergenciaNombre,
        @Size(max = 30) String contactoEmergenciaTelefono,
        @Size(max = 1000) String observaciones,
        String estado,
        Set<Long> disciplinaIds,
        /** Sucursal donde se inscribe. Null = sin asignar (visible centro-wide). Obligatorio si quien lo crea esta acotado a una sucursal. */
        Long sucursalId,
        /** Menor de edad: telefono es el de su padre o tutor, que puede compartir con sus hermanos. */
        Boolean menorDeEdad,
        @Size(max = 150) String tutorNombre,
        LocalDate tutorFechaNacimiento,
        Boolean telefonoCompartido
) {}
