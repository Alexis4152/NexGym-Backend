package com.nexora.sport.service;

import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.model.Alumno;
import com.nexora.sport.util.Telefono;

import java.time.LocalDate;
import java.util.List;

/**
 * Telefono del alumno: obligatorio y unico en su centro. Excepcion: un menor de edad usa el de su padre
 * o tutor, y con la casilla "comparte" puede ser el mismo de sus hermanos (o de su papa, si tambien es alumno).
 */
final class ReglaTelefonoAlumno {

    private ReglaTelefonoAlumno() {}

    /** La fecha de nacimiento es opcional, pero si esta debe coincidir con la casilla de menor de edad. */
    static void validarEdad(LocalDate nacimiento, boolean menor, String tutor, LocalDate hoy) {
        if (nacimiento != null) {
            boolean esMenor = nacimiento.plusYears(18).isAfter(hoy);
            if (esMenor && !menor) throw error("menorDeEdad", "Por su fecha de nacimiento es menor de edad: marca la casilla");
            if (!esMenor && menor) throw error("menorDeEdad", "Por su fecha de nacimiento ya es mayor de edad: quita la casilla y captura su propio teléfono");
        }
        if (menor && (tutor == null || tutor.isBlank())) throw error("tutorNombre", "Captura el nombre del padre o tutor");
    }

    static void validarCapturado(String telefono, boolean menor) {
        if (Telefono.clave(telefono) == null) {
            throw error("telefono", menor ? "El teléfono del padre o tutor es obligatorio" : "El teléfono es obligatorio");
        }
    }

    /** otros = los demas alumnos del centro con ese numero. */
    static void validarUnico(String telefono, boolean menor, boolean comparte, List<Alumno> otros) {
        if (!Telefono.completo(telefono)) throw error("telefono", "El teléfono debe tener 10 dígitos");
        if (menor && comparte) return;
        // A un adulto solo le estorba otro adulto: puede ser el papa cuyo numero ya usan sus hijos.
        otros.stream().filter(a -> menor || !a.isMenorDeEdad()).findFirst().ifPresent(a -> {
            throw error("telefono", menor
                    ? "Ese teléfono ya es de " + a.getNombre() + ". Si es su hermano o su papá, marca la casilla de compartir"
                    : "Ese teléfono ya es de " + a.getNombre() + ". Cada alumno debe tener su propio número");
        });
    }

    private static FieldConflictException error(String campo, String mensaje) {
        return new FieldConflictException(campo, mensaje);
    }
}
