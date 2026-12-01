package com.nexora.sport.model;

public enum MetodoPago {
    EFECTIVO,
    TARJETA,
    TRANSFERENCIA,
    OTRO,
    /**
     * Venta a credito (fiado) a un alumno: no entra dinero en ese momento, queda como cargo en
     * su cuenta (ver MovimientoCredito). Solo con el modulo de creditos del centro activo.
     */
    CREDITO
}
