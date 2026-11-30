package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

/**
 * A que puede entrar un alumno en este momento (ver AsistenciaService#opciones). Recepcion
 * registra directo si hay una sola opcion disponible; si hay varias, elige una.
 *
 * @param motivo cuando no hay ninguna opcion disponible, por que (para mostrarlo tal cual).
 */
public record OpcionesAsistenciaDto(
        Long alumnoId,
        String alumnoNombre,
        String fotoUrl,
        List<Opcion> opciones,
        String motivo
) {
    /**
     * Una clase de hoy en horario, o el acceso libre a una disciplina.
     *
     * @param membresias las que pueden pagar esta entrada; la primera es la recomendada.
     * @param yaRegistrada ya tiene su asistencia de hoy a esto (no se puede repetir).
     * @param bloqueo si no se puede registrar (adeudo, ya registrada, clase llena), el motivo; null = disponible.
     * @param horarioFijo es uno de sus horarios fijos (su lugar ya esta apartado).
     * @param reservada tiene reserva para hoy en esta clase.
     * @param requiereInscripcion clase en la que no tiene lugar: hay que preguntarle si se queda
     *                            con ese horario fijo o solo entra hoy (modoInscripcion).
     * @param lugaresDisponibles lugares libres hoy en la clase (null en acceso libre).
     */
    public record Opcion(
            Long claseId,
            Long disciplinaId,
            String disciplinaNombre,
            boolean accesoLibre,
            String diaSemana,
            LocalTime horaInicio,
            LocalTime horaFin,
            String sucursalNombre,
            String instructorNombre,
            List<MembresiaOpcion> membresias,
            boolean yaRegistrada,
            String bloqueo,
            boolean horarioFijo,
            boolean reservada,
            boolean requiereInscripcion,
            Long lugaresDisponibles,
            Integer capacidad
    ) {}

    /** @param clasesRestantes null = sin limite de clases (no se le descuenta nada). */
    public record MembresiaOpcion(
            Long membresiaId,
            String planNombre,
            String tipoPlan,
            Integer clasesRestantes,
            java.time.LocalDate fechaFin,
            BigDecimal saldo
    ) {}
}
