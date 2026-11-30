package com.nexora.sport.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Lo normal es mandar una de las opciones que devolvio GET /api/asistencias/opciones:
 * membresiaId + claseId (clase) o membresiaId + disciplinaId (acceso libre). Sin
 * membresiaId el backend elige la primera membresia que cubra la disciplina.
 *
 * @param modoInscripcion solo cuando el alumno entra a una clase en la que no tenia lugar
 *                        (sin horario fijo ni reserva): "SIEMPRE" lo deja con ese horario
 *                        fijo, "SOLO_HOY" le aparta el lugar solo esta vez.
 */
public record AsistenciaRequest(
        @NotNull Long alumnoId,
        Long disciplinaId,
        Long claseId,
        Long membresiaId,
        @Pattern(regexp = "SIEMPRE|SOLO_HOY", message = "modoInscripcion debe ser SIEMPRE o SOLO_HOY")
        String modoInscripcion
) {}
