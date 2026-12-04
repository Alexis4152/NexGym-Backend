package com.nexora.sport.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/** Payloads y vista de las ventanas de mantenimiento (ver VentanaMantenimientoService). */
public final class VentanaMantenimientoDtos {

    private VentanaMantenimientoDtos() {}

    /** Programar una ventana nueva. */
    public record CrearRequest(
            @NotNull(message = "Elige la fecha y hora de inicio")
            @Future(message = "La fecha/hora de inicio debe ser en el futuro")
            LocalDateTime inicio,
            @NotNull(message = "Elige la fecha y hora de fin")
            LocalDateTime fin) {}

    /** Prolongar una ventana programada o en curso. */
    public record ExtenderRequest(
            @NotNull(message = "Elige la nueva hora de fin")
            LocalDateTime fin) {}

    /**
     * Misma forma para el panel del SUPER_ADMIN y para el aviso publico del Login: no lleva
     * nada sensible. fase = "PROGRAMADA" (no empieza) o "EN_CURSO" (ya empezo, no termina),
     * calculada contra la hora del servidor.
     */
    public record Vista(Long id, LocalDateTime inicio, LocalDateTime fin, String fase) {}
}
