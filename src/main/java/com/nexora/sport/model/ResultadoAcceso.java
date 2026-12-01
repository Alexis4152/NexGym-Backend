package com.nexora.sport.model;

/** Lo que paso cuando un alumno escaneo su QR en un dispositivo de acceso. */
public enum ResultadoAcceso {
    /** Entro a su horario fijo, su reserva o acceso libre. */
    ENTRADA,
    /** Entro a una clase que no es su horario (habia lugar): recepcion confirma si es solo hoy o cambia de horario. */
    ENTRADA_FUERA_HORARIO,
    /** Ya habia registrado su entrada de hoy a eso; no se vuelve a registrar. */
    YA_REGISTRADO,
    /** No se le dio acceso (membresia, adeudo, clase llena, cuenta inactiva, QR desconocido...). */
    RECHAZADO;

    /** Los que recepcion debe atender (los demas son solo informativos). */
    public boolean requiereAtencion() {
        return this == ENTRADA_FUERA_HORARIO || this == RECHAZADO;
    }
}
