package com.nexora.sport.service;

import com.nexora.sport.model.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

/** Que membresia sirve hoy para pasar lista y que disciplinas cubre. */
class ReglasMembresiaTest {

    // Los metodos probados no usan dependencias: basta una instancia sin inyectar nada.
    private final MembresiaService service = mock(MembresiaService.class, CALLS_REAL_METHODS);
    private final LocalDate hoy = LocalDate.now();

    private static Disciplina disciplina(long id) {
        Disciplina d = new Disciplina();
        d.setId(id);
        return d;
    }

    private Membresia membresia(EstadoMembresia estado, LocalDate inicio, LocalDate fin, Integer clasesRestantes) {
        MembresiaPlan plan = new MembresiaPlan();
        Membresia m = new Membresia();
        m.setPlan(plan);
        m.setEstado(estado);
        m.setFechaInicio(inicio);
        m.setFechaFin(fin);
        m.setClasesRestantes(clasesRestantes);
        return m;
    }

    @Test
    void activaDentroDeVigenciaSirve() {
        assertTrue(service.esUsableHoy(membresia(EstadoMembresia.ACTIVA, hoy.minusDays(5), hoy.plusDays(5), null)));
        assertTrue(service.esUsableHoy(membresia(EstadoMembresia.ACTIVA, hoy, null, 3)));
    }

    @Test
    void vencidaSinClasesOFuturaNoSirve() {
        assertFalse(service.esUsableHoy(membresia(EstadoMembresia.ACTIVA, hoy.minusDays(30), hoy.minusDays(1), null)));
        assertFalse(service.esUsableHoy(membresia(EstadoMembresia.ACTIVA, hoy.minusDays(5), null, 0)));
        assertFalse(service.esUsableHoy(membresia(EstadoMembresia.ACTIVA, hoy.plusDays(1), hoy.plusDays(30), null)));
        assertFalse(service.esUsableHoy(membresia(EstadoMembresia.SUSPENDIDA, hoy.minusDays(5), hoy.plusDays(5), null)));
        assertFalse(service.esUsableHoy(membresia(EstadoMembresia.CANCELADA, hoy.minusDays(5), hoy.plusDays(5), null)));
    }

    @Test
    void pendienteSoloSirveElDiaQueSeCompro() {
        Membresia m = membresia(EstadoMembresia.PENDIENTE, hoy.plusDays(1), hoy.plusDays(31), null);
        assertFalse(service.esUsableHoy(m));
        m.setFechaInicioAnticipable(hoy);
        assertTrue(service.esUsableHoy(m));
        m.setFechaInicioAnticipable(hoy.minusDays(1));
        assertFalse(service.esUsableHoy(m));
    }

    @Test
    void coberturaDeDisciplinas() {
        Disciplina box = disciplina(1), pesas = disciplina(2);

        Membresia completo = membresia(EstadoMembresia.ACTIVA, hoy, null, null);
        completo.getPlan().setAccesoCompleto(true);
        assertTrue(service.cubreDisciplina(completo, pesas));

        Membresia soloBox = membresia(EstadoMembresia.ACTIVA, hoy, null, null);
        soloBox.getPlan().setDisciplinas(Set.of(box, pesas));
        soloBox.setDisciplinas(Set.of(box)); // eligio solo box del combo
        assertTrue(service.cubreDisciplina(soloBox, box));
        assertFalse(service.cubreDisciplina(soloBox, pesas));

        Membresia planSinRestriccion = membresia(EstadoMembresia.ACTIVA, hoy, null, null);
        assertTrue(service.cubreDisciplina(planSinRestriccion, pesas));

        assertTrue(service.cubreDisciplina(soloBox, null), "sin disciplina = acceso general");
    }

    @Test
    void disciplinasPermitidasDelPlan() {
        MembresiaPlan plan = new MembresiaPlan();
        assertNull(InicioMembresiaService.disciplinasPermitidas(plan, Set.of()), "plan sin disciplinas = todas");
        plan.setDisciplinas(Set.of(disciplina(1), disciplina(2)));
        assertEquals(Set.of(1L, 2L), InicioMembresiaService.disciplinasPermitidas(plan, Set.of()));
        assertEquals(Set.of(2L), InicioMembresiaService.disciplinasPermitidas(plan, Set.of(disciplina(2))));
        plan.setAccesoCompleto(true);
        assertNull(InicioMembresiaService.disciplinasPermitidas(plan, Set.of(disciplina(2))));
    }
}
