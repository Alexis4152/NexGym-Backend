package com.nexora.sport.service;

import com.nexora.sport.model.EstadoMembresia;
import com.nexora.sport.model.Membresia;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Cuando se puede renovar una membresia y cuando empieza la nueva. La usan el servicio (al renovar)
 * y el DTO (para deshabilitar el boton y decir por que).
 */
final class ReglaRenovacion {

    /** Los mismos limites con los que se marca "Proxima a vencer" y "Clases por agotarse". */
    static final int DIAS_ANTES = 7;
    static final int CLASES_ANTES = 2;

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ReglaRenovacion() {}

    /** Por que no se puede renovar hoy; null si se puede. yaRenovada: tiene una renovacion no cancelada. */
    static String motivoNoRenovable(Membresia m, boolean yaRenovada, LocalDate hoy) {
        if (m.getEstado() == EstadoMembresia.CANCELADA) return "Está cancelada: registra una membresía nueva";
        if (yaRenovada) return "Ya está renovada";
        if (m.getEstado() == EstadoMembresia.SUSPENDIDA) return "Está suspendida: reanúdala para poder renovarla";
        if (m.getEstado() == EstadoMembresia.PENDIENTE) return "Todavía no empieza";
        if (m.getEstado() == EstadoMembresia.VENCIDA) return null;
        if (m.getClasesRestantes() != null && m.getClasesRestantes() <= CLASES_ANTES) return null;
        if (m.getFechaFin() == null) {
            return m.getClasesRestantes() != null
                    ? "Podrás renovar cuando le queden " + CLASES_ANTES + " clases o menos" : "Esta membresía no vence";
        }
        LocalDate desde = m.getFechaFin().minusDays(DIAS_ANTES);
        return hoy.isBefore(desde) ? "Podrás renovar a partir del " + desde.format(FECHA) : null;
    }

    /** Al dia siguiente de vencer la actual (no se pierden dias); hoy si ya vencio o ya no le quedan clases. */
    static LocalDate inicio(Membresia anterior, LocalDate hoy) {
        boolean sinClases = anterior.getClasesRestantes() != null && anterior.getClasesRestantes() <= 0;
        boolean vigente = anterior.getFechaFin() != null && !anterior.getFechaFin().isBefore(hoy);
        return vigente && !sinClases ? anterior.getFechaFin().plusDays(1) : hoy;
    }
}
