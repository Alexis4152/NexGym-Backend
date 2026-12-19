package com.nexora.sport.model;

/** Estado del correo de un {@link ReporteFinDia}. */
public enum EstadoReporteFinDia {
    /** Todavia no le llega a todos sus destinatarios: se reintenta cada 5 min hasta las 5:00 a. m. */
    PENDIENTE,
    /** Le llego a todos los destinatarios. */
    ENVIADO,
    /** Llego a su hora limite sin enviarse: solo se puede reenviar a mano desde el historial. */
    FALLIDO
}
