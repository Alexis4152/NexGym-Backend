package com.nexora.sport.service;

import com.nexora.sport.model.Permiso;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.security.PermisoEvaluator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Descuentos sobre planes y productos (homologado con DemoPV, SaleService#validateDiscountLimit,
 * pero con el tope por plan/articulo en vez de uno solo por tienda):
 *  - Fijar los topes requiere DESCUENTOS_CONFIGURAR; aplicar un descuento al cobrar, DESCUENTOS_APLICAR.
 *    Los dos solo los otorga el Dueño (Permiso#otorgaSoloElDueno).
 *  - Tope en monto (por pieza en productos) y en % del importe, opcionales e independientes: si
 *    estan los dos, manda el mas restrictivo. Si no hay ninguno, no se puede descontar: un plan o
 *    articulo recien creado nunca queda con descuento libre.
 * El frontend hace la misma cuenta para avisar antes de enviar; esta es la validacion real.
 */
public final class TopeDescuento {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private TopeDescuento() {}

    /**
     * Valida el descuento de un cobro. No hace nada si el descuento es cero.
     *
     * @param bruto    importe antes del descuento (precio x cantidad)
     * @param cantidad piezas (1 para membresias): el tope en monto es por pieza
     */
    public static void validarAplicacion(Usuario actor, String concepto, BigDecimal descuento, BigDecimal bruto,
                                         int cantidad, BigDecimal maxMonto, BigDecimal maxPorcentaje) {
        if (descuento == null || descuento.signum() == 0) return;
        if (descuento.signum() < 0 || descuento.compareTo(bruto) > 0) {
            throw new IllegalArgumentException("El descuento de \"" + concepto + "\" no es valido");
        }
        if (!PermisoEvaluator.tiene(actor, Permiso.DESCUENTOS_APLICAR)) {
            throw new IllegalStateException("No tienes permiso para aplicar descuentos; pidele al dueño que te lo otorgue");
        }
        if (maxMonto == null && maxPorcentaje == null) {
            throw new IllegalStateException("\"" + concepto + "\" no tiene un tope de descuento configurado; "
                    + "el dueño debe fijarlo antes de poder descontarle");
        }
        if (maxMonto != null && descuento.compareTo(maxMonto.multiply(BigDecimal.valueOf(cantidad))) > 0) {
            throw new IllegalStateException("El descuento maximo para \"" + concepto + "\" es de $" + maxMonto
                    + (cantidad > 1 ? " por pieza" : ""));
        }
        if (maxPorcentaje != null && descuento.compareTo(porcentajeDe(bruto, maxPorcentaje)) > 0) {
            throw new IllegalStateException("El descuento maximo para \"" + concepto + "\" es del "
                    + maxPorcentaje.stripTrailingZeros().toPlainString() + "%");
        }
    }

    /** Lo mas que se le puede descontar a un importe con esos topes (cero si no tiene ninguno). */
    public static BigDecimal maximoPermitido(BigDecimal bruto, int cantidad, BigDecimal maxMonto, BigDecimal maxPorcentaje) {
        if (maxMonto == null && maxPorcentaje == null) return BigDecimal.ZERO;
        BigDecimal max = bruto;
        if (maxMonto != null) max = max.min(maxMonto.multiply(BigDecimal.valueOf(cantidad)));
        if (maxPorcentaje != null) max = max.min(porcentajeDe(bruto, maxPorcentaje));
        return max.max(BigDecimal.ZERO);
    }

    /**
     * Al guardar un plan/articulo: cambiar sus topes requiere DESCUENTOS_CONFIGURAR (quien solo
     * edita el precio o el nombre los manda sin cambios y pasa). Valida rangos.
     */
    public static void validarConfiguracion(Usuario actor, BigDecimal montoActual, BigDecimal porcentajeActual,
                                            BigDecimal montoNuevo, BigDecimal porcentajeNuevo) {
        if (montoNuevo != null && montoNuevo.signum() < 0) {
            throw new IllegalArgumentException("El descuento maximo en monto no puede ser negativo");
        }
        if (porcentajeNuevo != null && (porcentajeNuevo.signum() < 0 || porcentajeNuevo.compareTo(CIEN) > 0)) {
            throw new IllegalArgumentException("El descuento maximo en % debe estar entre 0 y 100");
        }
        exigirConfigurarSiCambia(actor, montoActual, montoNuevo);
        exigirConfigurarSiCambia(actor, porcentajeActual, porcentajeNuevo);
    }

    /** Cualquier otro valor de descuento configurable (p. ej. el % publico de apartado). */
    public static void exigirConfigurarSiCambia(Usuario actor, BigDecimal actual, BigDecimal nuevo) {
        if (iguales(actual, nuevo)) return;
        if (!PermisoEvaluator.tiene(actor, Permiso.DESCUENTOS_CONFIGURAR)) {
            throw new IllegalStateException("No tienes permiso para configurar descuentos; solo el dueño o a quien el se lo otorgue");
        }
    }

    private static boolean iguales(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return Objects.equals(a, b) || esCero(a) && esCero(b);
        return a.compareTo(b) == 0;
    }

    private static boolean esCero(BigDecimal v) {
        return v == null || v.signum() == 0;
    }

    private static BigDecimal porcentajeDe(BigDecimal importe, BigDecimal porcentaje) {
        return importe.multiply(porcentaje).divide(CIEN, 2, RoundingMode.HALF_UP);
    }
}
