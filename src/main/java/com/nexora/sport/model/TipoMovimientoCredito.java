package com.nexora.sport.model;

/** Renglon de una cuenta de credito: CARGO = venta a credito; ABONO = pago a cuenta;
 * INTERES = interes de una compra (con ventaId) o por deuda (sin ventaId). */
public enum TipoMovimientoCredito {
    CARGO,
    ABONO,
    INTERES
}
