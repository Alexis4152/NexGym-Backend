package com.nexora.sport.dto.publico;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Lo que ve el alumno en su enlace personal "Mis clases" (sin cuenta). */
public record MisClasesDto(
        String alumnoNombre,
        String centroNombre,
        String centroLogoUrl,
        String colorPrimario,
        List<Horario> horarios,
        List<ReservaItem> reservas
) {
    /** Un horario fijo con sus proximas fechas. */
    public record Horario(
            Long inscripcionId,
            String disciplinaNombre,
            String diaSemana,
            LocalTime horaInicio,
            LocalTime horaFin,
            String sucursalNombre,
            /** false = su membresia ya no cubre la clase: no tiene lugar apartado. */
            boolean lugarApartado,
            List<Fecha> fechas
    ) {}

    /**
     * @param avisoId     si ya aviso que no ira ese dia (se puede quitar con "Siempre sí voy").
     * @param puedeAvisar se puede avisar ahora (fecha futura o clase de hoy que aun no empieza).
     * @param nota        por que no se puede ("El centro no abre ese día", "La clase ya empezó"); null si se puede.
     */
    public record Fecha(LocalDate fecha, Long avisoId, boolean puedeAvisar, String nota) {}

    /** Reserva suelta (una sola fecha) que todavia puede cancelar. */
    public record ReservaItem(
            Long reservaId,
            String disciplinaNombre,
            LocalDate fecha,
            LocalTime horaInicio,
            String sucursalNombre,
            boolean cancelable
    ) {}
}
