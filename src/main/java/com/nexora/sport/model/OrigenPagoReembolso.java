package com.nexora.sport.model;

/** De donde salio el dinero con que se pago un {@link Reembolso}. */
public enum OrigenPagoReembolso {
    /** De la caja de un corte abierto: queda una salida REEMBOLSO en ese corte. */
    CORTE,
    /** Por fuera de la caja (transferencia o efectivo externo): no toca ningun corte. */
    EXTERNO
}
