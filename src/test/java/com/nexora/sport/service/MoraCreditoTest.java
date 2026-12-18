package com.nexora.sport.service;

import com.nexora.sport.model.MovimientoCredito;
import com.nexora.sport.model.TipoMovimientoCredito;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Mora semanal del credito a plazo y el calculo del viernes de cobro de productos. */
class MoraCreditoTest {

    private static final BigDecimal MORA = new BigDecimal("50.00");
    private static final LocalDate HOY = LocalDate.of(2026, 12, 10); // jueves

    private MovimientoCredito cargoMembresia(Long pagoMembresiaId, LocalDate vence, LocalDate limite) {
        MovimientoCredito m = new MovimientoCredito();
        m.setTipo(TipoMovimientoCredito.CARGO);
        m.setPagoMembresiaId(pagoMembresiaId);
        m.setMonto(new BigDecimal("300"));
        m.setVenceEl(vence);
        m.setLimiteEl(limite);
        return m;
    }

    private MovimientoCredito moraPrevia(Long pagoMembresiaId) {
        MovimientoCredito m = new MovimientoCredito();
        m.setTipo(TipoMovimientoCredito.INTERES);
        m.setMora(true);
        m.setPagoMembresiaId(pagoMembresiaId);
        m.setMonto(MORA);
        return m;
    }

    @Test
    void cobraUnaMoraPorCadaSemanaVencida() {
        List<MovimientoCredito> movs = List.of(cargoMembresia(1L, HOY.minusWeeks(3), HOY.plusWeeks(5)));
        List<MoraCredito.Cargo> cargos = MoraCredito.pendientes(movs, MORA, HOY);
        assertEquals(3, cargos.size());
        assertTrue(cargos.stream().allMatch(c -> c.monto().compareTo(MORA) == 0));
        assertTrue(cargos.stream().allMatch(c -> c.pagoMembresiaId().equals(1L)));
    }

    @Test
    void noRepiteLasSemanasYaCargadas() {
        List<MovimientoCredito> movs = new ArrayList<>();
        movs.add(cargoMembresia(1L, HOY.minusWeeks(3), HOY.plusWeeks(5)));
        movs.add(moraPrevia(1L)); // una semana ya cobrada
        assertEquals(2, MoraCredito.pendientes(movs, MORA, HOY).size());
    }

    @Test
    void noPasaDelTopeDeMeses() {
        // vence hace 6 semanas, pero el tope fue hace 2: solo corren las 4 semanas hasta el tope.
        List<MovimientoCredito> movs = List.of(cargoMembresia(1L, HOY.minusWeeks(6), HOY.minusWeeks(2)));
        assertEquals(4, MoraCredito.pendientes(movs, MORA, HOY).size());
    }

    @Test
    void sinMoraConfiguradaNoCobra() {
        List<MovimientoCredito> movs = List.of(cargoMembresia(1L, HOY.minusWeeks(3), HOY.plusWeeks(5)));
        assertTrue(MoraCredito.pendientes(movs, null, HOY).isEmpty());
        assertTrue(MoraCredito.pendientes(movs, BigDecimal.ZERO, HOY).isEmpty());
    }

    @Test
    void noCobraMoraAntesDelPlazo() {
        List<MovimientoCredito> movs = List.of(cargoMembresia(1L, HOY.plusWeeks(1), HOY.plusWeeks(5)));
        assertTrue(MoraCredito.pendientes(movs, MORA, HOY).isEmpty());
    }

    @Test
    void detectaElTopePasado() {
        assertTrue(MoraCredito.pasoElTope(List.of(cargoMembresia(1L, HOY.minusWeeks(6), HOY.minusDays(1))), HOY));
        assertFalse(MoraCredito.pasoElTope(List.of(cargoMembresia(1L, HOY.minusWeeks(1), HOY.plusWeeks(4))), HOY));
    }

    @Test
    void detectaProductoVencido() {
        MovimientoCredito prod = new MovimientoCredito();
        prod.setTipo(TipoMovimientoCredito.CARGO);
        prod.setVentaId(99L);
        prod.setMonto(new BigDecimal("100"));
        prod.setVenceEl(HOY.minusDays(1));
        assertTrue(MoraCredito.tieneProductoVencido(List.of(prod), HOY));
        prod.setVenceEl(HOY.plusDays(1));
        assertFalse(MoraCredito.tieneProductoVencido(List.of(prod), HOY));
    }

    @Test
    void proximoDiaPagoCaeEnElDiaElegido() {
        var viernes = java.time.DayOfWeek.FRIDAY;
        assertEquals(LocalDate.of(2026, 12, 11), CreditoService.proximoDiaPago(LocalDate.of(2026, 12, 7), viernes)); // lunes -> viernes
        assertEquals(LocalDate.of(2026, 12, 11), CreditoService.proximoDiaPago(LocalDate.of(2026, 12, 11), viernes)); // viernes -> hoy
        assertEquals(LocalDate.of(2026, 12, 18), CreditoService.proximoDiaPago(LocalDate.of(2026, 12, 12), viernes)); // sabado -> siguiente viernes
        // Otro dia configurado (miercoles) y null = viernes por defecto.
        assertEquals(LocalDate.of(2026, 12, 9), CreditoService.proximoDiaPago(LocalDate.of(2026, 12, 7), java.time.DayOfWeek.WEDNESDAY)); // lunes -> miercoles
        assertEquals(LocalDate.of(2026, 12, 11), CreditoService.proximoDiaPago(LocalDate.of(2026, 12, 7), null)); // null -> viernes
    }
}
