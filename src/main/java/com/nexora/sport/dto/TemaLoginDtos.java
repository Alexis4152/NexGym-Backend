package com.nexora.sport.dto;

import jakarta.validation.constraints.NotNull;

/** Tema de temporada del inicio de sesion (ver TemaLoginService). */
public final class TemaLoginDtos {

    private TemaLoginDtos() {}

    /**
     * Lo que el Login necesita saber: si muestra el tema del mes. El mes en si lo decide el
     * front con la hora de Mexico. No lleva nada sensible: lo leen igual el endpoint publico y
     * el panel del SUPER_ADMIN.
     */
    public record Vista(boolean temporadaActiva) {}

    /** Cuerpo de PUT /api/admin/tema-login. */
    public record ActualizarRequest(@NotNull(message = "Indica si el tema de temporada está activado") Boolean temporadaActiva) {}
}
