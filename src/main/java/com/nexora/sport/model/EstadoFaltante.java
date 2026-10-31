package com.nexora.sport.model;

/** Estado de un {@link Faltante} segun lo que la persona ya pago. */
public enum EstadoFaltante {
    PENDIENTE,
    /** Ya abono una parte. */
    PARCIAL,
    PAGADO
}
