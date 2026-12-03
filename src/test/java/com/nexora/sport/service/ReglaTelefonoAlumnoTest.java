package com.nexora.sport.service;

import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.model.Alumno;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReglaTelefonoAlumnoTest {

    private static final String TEL = "+52 5553010010";
    private static final LocalDate HOY = LocalDate.of(2026, 12, 3);

    private static Alumno otro(boolean menor) {
        Alumno a = new Alumno();
        a.setNombre("Otro");
        a.setMenorDeEdad(menor);
        return a;
    }

    private static void rechaza(Runnable r) {
        assertThrows(FieldConflictException.class, r::run);
    }

    @Test
    void esObligatorioYCompleto() {
        rechaza(() -> ReglaTelefonoAlumno.validarCapturado(" ", false));
        rechaza(() -> ReglaTelefonoAlumno.validarUnico("+52 555", true, true, List.of()));
    }

    @Test
    void unAdultoNoComparteConOtroAdultoAunqueMarqueLaCasilla() {
        rechaza(() -> ReglaTelefonoAlumno.validarUnico(TEL, false, false, List.of(otro(false))));
        rechaza(() -> ReglaTelefonoAlumno.validarUnico(TEL, false, true, List.of(otro(false))));
        ReglaTelefonoAlumno.validarUnico(TEL, false, false, List.of(otro(true)));
    }

    @Test
    void unMenorSoloComparteConLaCasilla() {
        rechaza(() -> ReglaTelefonoAlumno.validarUnico(TEL, true, false, List.of(otro(true))));
        rechaza(() -> ReglaTelefonoAlumno.validarUnico(TEL, true, false, List.of(otro(false))));
        ReglaTelefonoAlumno.validarUnico(TEL, true, true, List.of(otro(true), otro(false)));
    }

    @Test
    void laCasillaDebeCoincidirConSuEdadYPideTutor() {
        LocalDate cumpleHoy = HOY.minusYears(18);
        rechaza(() -> ReglaTelefonoAlumno.validarEdad(cumpleHoy, true, "Papá", HOY));
        rechaza(() -> ReglaTelefonoAlumno.validarEdad(cumpleHoy.plusDays(1), false, null, HOY));
        rechaza(() -> ReglaTelefonoAlumno.validarEdad(null, true, " ", HOY));
        ReglaTelefonoAlumno.validarEdad(cumpleHoy, false, null, HOY);
        ReglaTelefonoAlumno.validarEdad(cumpleHoy.plusDays(1), true, "Papá", HOY);
        ReglaTelefonoAlumno.validarEdad(null, false, null, HOY);
    }
}
