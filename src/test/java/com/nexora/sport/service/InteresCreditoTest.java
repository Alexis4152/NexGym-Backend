package com.nexora.sport.service;

import com.nexora.sport.model.MovimientoCredito;
import com.nexora.sport.model.TipoMovimientoCredito;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Interes por deuda: 10% cada 30 dias. */
class InteresCreditoTest {

    private static final LocalDateTime DIA_0 = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final BigDecimal DIEZ = new BigDecimal("10");

    private final List<MovimientoCredito> movs = new ArrayList<>();

    @Test
    void elPorcentajeSeRedondeaACentavos() {
        assertEquals(new BigDecimal("3.33"), InteresCredito.porcentaje(new BigDecimal("33.33"), DIEZ));
        assertEquals(0, InteresCredito.porcentaje(new BigDecimal("100"), null).signum());
    }

    @Test
    void antesDeCumplirElPeriodoNoSeCobra() {
        cargo(0, "100");
        assertTrue(a(29).isEmpty());
    }

    @Test
    void alCumplirElPeriodoSeCobraSobreLoQueDebe() {
        cargo(0, "100");
        var c = a(30);
        assertEquals(1, c.size());
        assertEquals(new BigDecimal("10.00"), c.get(0).monto());
        assertEquals(DIA_0.plusDays(30), c.get(0).fecha());
    }

    @Test
    void noSeCobraInteresSobreInteresNiDosVecesElMismoPeriodo() {
        cargo(0, "100");
        interes(30, "10", false);
        assertTrue(a(59).isEmpty());
        assertEquals(new BigDecimal("10.00"), a(60).get(0).monto());
    }

    @Test
    void siElServidorEstuvoApagadoSeCobranLosPeriodosCompletos() {
        cargo(0, "100");
        assertEquals(3, a(95).size());
    }

    @Test
    void unaCompraRecienteNoPagaElPeriodoCompleto() {
        cargo(0, "100");
        cargo(29, "500");
        assertEquals(new BigDecimal("10.00"), a(30).get(0).monto());
        assertEquals(new BigDecimal("60.00"), a(60).get(1).monto());
    }

    @Test
    void losAbonosBajanLaBase() {
        cargo(0, "100");
        abono(10, "60");
        assertEquals(new BigDecimal("4.00"), a(30).get(0).monto());
    }

    @Test
    void elAbonoCubrePrimeroLosIntereses() {
        cargo(0, "100");
        interes(30, "10", false);
        abono(31, "30"); // 10 de interes + 20 de compra
        assertEquals(new BigDecimal("8.00"), a(60).get(0).monto());
    }

    @Test
    void siLiquidoYVolvioADeberElConteoEmpiezaDeNuevo() {
        cargo(0, "100");
        abono(20, "100");
        cargo(25, "50");
        assertTrue(a(54).isEmpty());
        assertEquals(new BigDecimal("5.00"), a(55).get(0).monto());
    }

    @Test
    void noSeCobraNadaDeAntesDeActivarlo() {
        cargo(0, "100");
        assertTrue(InteresCredito.pendientes(movs, DIEZ, 30, DIA_0.plusDays(100), DIA_0.plusDays(129)).isEmpty());
        assertEquals(1, InteresCredito.pendientes(movs, DIEZ, 30, DIA_0.plusDays(100), DIA_0.plusDays(130)).size());
        assertTrue(InteresCredito.pendientes(movs, DIEZ, 30, null, DIA_0.plusDays(130)).isEmpty());
    }

    @Test
    void unInteresPerdonadoNoSeVuelveACobrar() {
        cargo(0, "100");
        interes(30, "10", true);
        assertTrue(a(59).isEmpty());
    }

    @Test
    void elInteresDeUnaMembresiaNoCuentaComoInteresDeDeuda() {
        cargo(0, "100");
        interes(10, "10", false);
        movs.get(1).setPagoMembresiaId(5L);
        assertEquals(DIA_0.plusDays(30), a(30).get(0).fecha());
        assertEquals(new BigDecimal("10.00"), a(30).get(0).monto());
    }

    private List<InteresCredito.Cargo> a(int dia) {
        return InteresCredito.pendientes(movs, DIEZ, 30, DIA_0.minusDays(500), DIA_0.plusDays(dia));
    }

    private void cargo(int dia, String monto) { agregar(TipoMovimientoCredito.CARGO, dia, monto, false); }

    private void abono(int dia, String monto) { agregar(TipoMovimientoCredito.ABONO, dia, monto, false); }

    private void interes(int dia, String monto, boolean cancelado) { agregar(TipoMovimientoCredito.INTERES, dia, monto, cancelado); }

    private void agregar(TipoMovimientoCredito tipo, int dia, String monto, boolean cancelado) {
        MovimientoCredito m = new MovimientoCredito();
        m.setTipo(tipo);
        m.setMonto(new BigDecimal(monto));
        m.setCreatedAt(DIA_0.plusDays(dia));
        m.setCancelado(cancelado);
        movs.add(m);
    }
}
