package com.nexora.sport.model;

/** Lo que maneja un dispositivo de acceso. */
public enum TipoControlAcceso {
    /** Solo muestra el mensaje; el personal o el alumno deciden si pasa. */
    PANTALLA,
    /** Ademas abre un torniquete o puerta (la integracion con el equipo queda pendiente). */
    TORNIQUETE
}
