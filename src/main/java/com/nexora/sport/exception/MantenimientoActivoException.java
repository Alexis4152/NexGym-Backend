package com.nexora.sport.exception;

import java.time.LocalDateTime;

/**
 * Hay una ventana de mantenimiento en curso y el usuario no es SUPER_ADMIN: no puede iniciar
 * sesion ni operar hasta que termine. Se responde 503 con data.mantenimiento = true para que
 * el frontend muestre la pantalla de mantenimiento (ver GlobalExceptionHandler).
 */
public class MantenimientoActivoException extends RuntimeException {

    private final LocalDateTime fin;

    public MantenimientoActivoException(LocalDateTime fin) {
        super("El sistema está en mantenimiento. Intenta de nuevo cuando termine.");
        this.fin = fin;
    }

    public LocalDateTime getFin() {
        return fin;
    }
}
