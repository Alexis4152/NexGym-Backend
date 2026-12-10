package com.nexora.sport.model;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

/** Horario del acceso libre de un plan (gym, cardio): 24 horas, normal o cruzando la medianoche. */
class HorarioAccesoLibreTest {

    private static MembresiaPlan gym(boolean todoElDia, String abre, String cierra) {
        MembresiaPlan p = new MembresiaPlan();
        p.setNombre("Gym");
        p.setTipoAcceso(TipoAccesoPlan.ACCESO_LIBRE);
        p.setAccesoLibre24h(todoElDia);
        p.setAccesoLibreApertura(abre != null ? LocalTime.parse(abre) : null);
        p.setAccesoLibreCierre(cierra != null ? LocalTime.parse(cierra) : null);
        return p;
    }

    @Test
    void veinticuatroHorasSiempreAbre() {
        MembresiaPlan p = gym(true, null, null);
        assertTrue(p.accesoLibreAbiertoA(LocalTime.of(3, 0)));
        assertEquals("24 horas", p.horarioAccesoLibre());
    }

    @Test
    void horarioNormal() {
        MembresiaPlan p = gym(false, "06:00", "22:00");
        assertTrue(p.accesoLibreAbiertoA(LocalTime.of(6, 0)));
        assertTrue(p.accesoLibreAbiertoA(LocalTime.of(21, 59)));
        assertFalse(p.accesoLibreAbiertoA(LocalTime.of(22, 0)));
        assertFalse(p.accesoLibreAbiertoA(LocalTime.of(5, 30)));
        assertEquals("06:00 a 22:00", p.horarioAccesoLibre());
    }

    @Test
    void horarioQueCruzaLaMedianoche() {
        MembresiaPlan p = gym(false, "18:00", "02:00");
        assertTrue(p.accesoLibreAbiertoA(LocalTime.of(23, 30)));
        assertTrue(p.accesoLibreAbiertoA(LocalTime.of(1, 0)));
        assertFalse(p.accesoLibreAbiertoA(LocalTime.of(12, 0)));
    }

    @Test
    void tiposDeAccesoQuePermitenCadaCosa() {
        MembresiaPlan p = new MembresiaPlan();
        p.setTipoAcceso(TipoAccesoPlan.ACCESO_LIBRE);
        assertTrue(p.daAccesoLibre());
        assertFalse(p.daClases());
        p.setTipoAcceso(TipoAccesoPlan.AMBAS);
        assertTrue(p.daAccesoLibre());
        assertTrue(p.daClases());
        p.setTipoAcceso(TipoAccesoPlan.POR_CLASES);
        assertFalse(p.daAccesoLibre());
        assertTrue(p.daClases());
        // Null (planes creados antes del tipo de acceso) se trata como AMBAS.
        p.setTipoAcceso(null);
        assertTrue(p.daAccesoLibre());
        assertTrue(p.daClases());
    }
}
