package com.nexora.sport.service;

import com.nexora.sport.model.EstadoMembresia;
import com.nexora.sport.model.Membresia;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ReglaRenovacionTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 3);

    @Test
    void activaConMasDeSieteDiasNoYConSieteSi() {
        assertEquals("Podrás renovar a partir del 04/12/2026", motivo(m(EstadoMembresia.ACTIVA, HOY.plusDays(8), null)));
        assertNull(motivo(m(EstadoMembresia.ACTIVA, HOY.plusDays(7), null)));
        assertNull(motivo(m(EstadoMembresia.ACTIVA, HOY, null)));
    }

    @Test
    void conDosClasesOMenosSiAunqueFalteMucho() {
        assertNotNull(motivo(m(EstadoMembresia.ACTIVA, HOY.plusDays(40), 3)));
        assertNull(motivo(m(EstadoMembresia.ACTIVA, HOY.plusDays(40), 2)));
        assertNull(motivo(m(EstadoMembresia.ACTIVA, null, 0)));
        assertNotNull(motivo(m(EstadoMembresia.ACTIVA, null, 5)));
    }

    @Test
    void vencidaSiYLosDemasEstadosNo() {
        assertNull(motivo(m(EstadoMembresia.VENCIDA, HOY.minusDays(20), null)));
        for (EstadoMembresia e : new EstadoMembresia[]{EstadoMembresia.SUSPENDIDA, EstadoMembresia.CANCELADA, EstadoMembresia.PENDIENTE}) {
            assertNotNull(motivo(m(e, HOY.plusDays(2), null)), e.name());
        }
    }

    @Test
    void unaYaRenovadaNoSeRenuevaOtraVez() {
        assertEquals("Ya está renovada", ReglaRenovacion.motivoNoRenovable(m(EstadoMembresia.ACTIVA, HOY.plusDays(2), null), true, HOY));
        assertEquals("Ya está renovada", ReglaRenovacion.motivoNoRenovable(m(EstadoMembresia.VENCIDA, HOY.minusDays(2), null), true, HOY));
    }

    @Test
    void laNuevaEmpiezaHoySiYaNoTieneClases() {
        assertEquals(HOY, ReglaRenovacion.inicio(m(EstadoMembresia.ACTIVA, HOY.plusDays(40), 0), HOY));
        assertEquals(HOY.plusDays(41), ReglaRenovacion.inicio(m(EstadoMembresia.ACTIVA, HOY.plusDays(40), 2), HOY));
        assertEquals(HOY.plusDays(6), ReglaRenovacion.inicio(m(EstadoMembresia.ACTIVA, HOY.plusDays(5), null), HOY));
        assertEquals(HOY, ReglaRenovacion.inicio(m(EstadoMembresia.VENCIDA, HOY.minusDays(3), null), HOY));
    }

    private static String motivo(Membresia m) {
        return ReglaRenovacion.motivoNoRenovable(m, false, HOY);
    }

    private static Membresia m(EstadoMembresia estado, LocalDate fin, Integer clases) {
        Membresia m = new Membresia();
        m.setEstado(estado);
        m.setFechaFin(fin);
        m.setClasesRestantes(clases);
        return m;
    }
}
