package com.nexora.sport.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Topes de descuento: lo que se valida ANTES de revisar permisos y el calculo del maximo. */
class TopeDescuentoTest {

    private static BigDecimal bd(String v) { return new BigDecimal(v); }

    @Test
    void sinTopesNoSePuedeDescontarNada() {
        assertEquals(0, TopeDescuento.maximoPermitido(bd("500"), 1, null, null).signum());
    }

    @Test
    void elMaximoEsElMenorEntreMontoPorPiezaYPorcentaje() {
        // 3 piezas de $100: tope $40 por pieza = $120; 30% de $300 = $90 -> gana $90
        assertEquals(0, bd("90.00").compareTo(TopeDescuento.maximoPermitido(bd("300"), 3, bd("40"), bd("30"))));
        // solo monto: $40 x 3 = $120
        assertEquals(0, bd("120").compareTo(TopeDescuento.maximoPermitido(bd("300"), 3, bd("40"), null)));
        // nunca mas que el importe
        assertEquals(0, bd("50").compareTo(TopeDescuento.maximoPermitido(bd("50"), 1, bd("80"), null)));
    }

    @Test
    void descuentoCeroONuloNoSeValida() {
        assertDoesNotThrow(() -> TopeDescuento.validarAplicacion(null, "X", BigDecimal.ZERO, bd("100"), 1, null, null));
        assertDoesNotThrow(() -> TopeDescuento.validarAplicacion(null, "X", null, bd("100"), 1, null, null));
    }

    @Test
    void descuentoNegativoOMayorAlImporteEsInvalido() {
        assertThrows(IllegalArgumentException.class,
                () -> TopeDescuento.validarAplicacion(null, "X", bd("-1"), bd("100"), 1, bd("50"), null));
        assertThrows(IllegalArgumentException.class,
                () -> TopeDescuento.validarAplicacion(null, "X", bd("101"), bd("100"), 1, bd("500"), null));
    }

    @Test
    void configuracionFueraDeRangoSeRechaza() {
        assertThrows(IllegalArgumentException.class,
                () -> TopeDescuento.validarConfiguracion(null, null, null, bd("-5"), null));
        assertThrows(IllegalArgumentException.class,
                () -> TopeDescuento.validarConfiguracion(null, null, null, null, bd("100.01")));
    }

    @Test
    void siNoCambianLosTopesNoPidePermiso() {
        // actor null: si pidiera el permiso truena; sin cambios no debe pedirlo
        assertDoesNotThrow(() -> TopeDescuento.validarConfiguracion(null, bd("50"), bd("10"), bd("50.00"), bd("10")));
        assertDoesNotThrow(() -> TopeDescuento.exigirConfigurarSiCambia(null, null, BigDecimal.ZERO));
    }
}
