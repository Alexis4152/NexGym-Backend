package com.nexora.sport.model;

public enum EstadoCompra {
    PLANEADA,
    /** Registrada y pagada; aun no "llega". No genera faltantes por ingresar. */
    PENDIENTE,
    /** Aceptada/recibida del proveedor (informativo): genera los faltantes por ingresar en
     * Inventario. NO toca el stock todavia (ver CompraService#recibir). */
    REALIZADA,
    /** Todas sus lineas ya fueron ingresadas al inventario por el encargado: stock aplicado
     * (ver CompraService#ingresar). */
    RECIBIDA,
    CANCELADA
}
