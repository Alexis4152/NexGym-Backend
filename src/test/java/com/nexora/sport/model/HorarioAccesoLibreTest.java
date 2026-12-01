package com.nexora.sport.model;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

/** Horario del acceso libre de una disciplina (gym, cardio): 24 horas, normal o cruzando la medianoche. */
class HorarioAccesoLibreTest {

    private static Disciplina gym(boolean todoElDia, String abre, String cierra) {
        Disciplina d = new Disciplina();
        d.setNombre("Gym");
        d.setModalidad(ModalidadDisciplina.ACCESO_LIBRE);
        d.setAccesoLibre24h(todoElDia);
        d.setAccesoLibreApertura(abre != null ? LocalTime.parse(abre) : null);
        d.setAccesoLibreCierre(cierra != null ? LocalTime.parse(cierra) : null);
        return d;
    }

    @Test
    void veinticuatroHorasSiempreAbre() {
        Disciplina d = gym(true, null, null);
        assertTrue(d.accesoLibreAbiertoA(LocalTime.of(3, 0)));
        assertEquals("24 horas", d.horarioAccesoLibre());
    }

    @Test
    void horarioNormal() {
        Disciplina d = gym(false, "06:00", "22:00");
        assertTrue(d.accesoLibreAbiertoA(LocalTime.of(6, 0)));
        assertTrue(d.accesoLibreAbiertoA(LocalTime.of(21, 59)));
        assertFalse(d.accesoLibreAbiertoA(LocalTime.of(22, 0)));
        assertFalse(d.accesoLibreAbiertoA(LocalTime.of(5, 30)));
        assertEquals("06:00 a 22:00", d.horarioAccesoLibre());
    }

    @Test
    void horarioQueCruzaLaMedianoche() {
        Disciplina d = gym(false, "18:00", "02:00");
        assertTrue(d.accesoLibreAbiertoA(LocalTime.of(23, 30)));
        assertTrue(d.accesoLibreAbiertoA(LocalTime.of(1, 0)));
        assertFalse(d.accesoLibreAbiertoA(LocalTime.of(12, 0)));
    }

    @Test
    void modalidadesQuePermitenCadaCosa() {
        Disciplina d = gym(true, null, null);
        assertTrue(d.permiteAccesoLibre());
        assertFalse(d.permiteClases());
        d.setModalidad(ModalidadDisciplina.MIXTA);
        assertTrue(d.permiteAccesoLibre());
        assertTrue(d.permiteClases());
        d.setModalidad(ModalidadDisciplina.CLASES);
        assertFalse(d.permiteAccesoLibre());
        assertTrue(d.permiteClases());
    }
}
