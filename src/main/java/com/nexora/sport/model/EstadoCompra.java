package com.nexora.sport.model;

public enum EstadoCompra {
    PLANEADA,
    PENDIENTE,
    REALIZADA,
    /** Registrada y pagada, con el stock ya aplicado a cada sucursal (ver CompraService#recibir). */
    RECIBIDA,
    CANCELADA
}
