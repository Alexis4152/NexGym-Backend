package com.nexora.sport.service;

import com.nexora.sport.model.Centro;
import com.nexora.sport.model.MetodoPago;

/** Con que se puede cobrar: efectivo y transferencia siempre; tarjeta solo si el super admin la activo.
 * "Otro" ya no se cobra (queda en el enum por los cobros anteriores). El credito tiene sus propias reglas. */
final class MetodosCobro {

    private MetodosCobro() {}

    static void validar(Centro centro, MetodoPago metodo) {
        if (metodo == MetodoPago.OTRO) {
            throw new IllegalStateException("El método de pago «Otro» ya no está disponible");
        }
        if (metodo == MetodoPago.TARJETA && !centro.isApartadosPagoTarjeta()) {
            throw new IllegalStateException("El pago con tarjeta está deshabilitado en este centro");
        }
    }
}
