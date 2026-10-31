package com.nexora.sport.model;

/** Como se cubrio un pago/abono de un {@link Faltante}. */
public enum MetodoPagoFaltante {
    /** Efectivo que entra a la caja de un corte abierto (queda como PAGO_FALTANTE en ese corte). */
    CAJA,
    TRANSFERENCIA,
    /** Efectivo entregado directamente a un administrador, fuera de cualquier caja. */
    EFECTIVO_EXTERNO,
    /** Descuento de nomina. */
    NOMINA
}
