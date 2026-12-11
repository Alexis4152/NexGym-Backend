package com.nexora.sport.service;

import com.nexora.sport.model.MovimientoCredito;
import com.nexora.sport.model.TipoMovimientoCredito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mora semanal del credito a plazo (Centro#creditoPlazosActivo), sin base de datos para poder
 * probarlo. Solo aplica a membresias a credito: pasado el plazo (CARGO#venceEl) se cobra un extra
 * fijo ({@code moraSemanal}, p.ej. $50) por cada semana vencida, hasta el tope (CARGO#limiteEl);
 * despues del tope deja de correr y entra el bloqueo (ver CreditoService).
 *
 * Deduplica contra las filas de mora ya cargadas (tipo=INTERES, mora=true) de ese mismo
 * pagoMembresiaId: nunca cobra dos veces la misma semana.
 */
final class MoraCredito {

    /** Un cargo de mora: cuanto, de que membresia (pagoMembresiaId) y la fecha de la semana vencida. */
    record Cargo(BigDecimal monto, Long pagoMembresiaId, LocalDate fecha) {}

    private MoraCredito() {}

    /**
     * Cargos de mora que ya se cumplieron y faltan por registrar.
     *
     * @param movimientos movimientos del alumno (con los cancelados), para contar la mora ya cargada
     * @param moraSemanal monto fijo por semana (null/<=0 = no se cobra mora)
     * @param hoy         dia de calculo
     */
    static List<Cargo> pendientes(List<MovimientoCredito> movimientos, BigDecimal moraSemanal, LocalDate hoy) {
        List<Cargo> cargos = new ArrayList<>();
        if (moraSemanal == null || moraSemanal.signum() <= 0 || movimientos == null) return cargos;

        // Semanas de mora ya cargadas por membresia.
        Map<Long, Integer> yaCargadas = new HashMap<>();
        for (MovimientoCredito m : movimientos) {
            if (m.isMora() && m.getPagoMembresiaId() != null) {
                yaCargadas.merge(m.getPagoMembresiaId(), 1, Integer::sum);
            }
        }

        for (MovimientoCredito m : movimientos) {
            if (m.isCancelado() || m.getTipo() != TipoMovimientoCredito.CARGO) continue;
            if (m.getPagoMembresiaId() == null || m.getVenceEl() == null) continue; // solo membresia a plazo
            LocalDate vence = m.getVenceEl();
            LocalDate ref = (m.getLimiteEl() != null && hoy.isAfter(m.getLimiteEl())) ? m.getLimiteEl() : hoy;
            if (!ref.isAfter(vence)) continue;
            long semanas = java.time.temporal.ChronoUnit.WEEKS.between(vence, ref); // semanas completas vencidas
            int previas = yaCargadas.getOrDefault(m.getPagoMembresiaId(), 0);
            for (long semana = previas + 1; semana <= semanas; semana++) {
                cargos.add(new Cargo(moraSemanal, m.getPagoMembresiaId(), vence.plusWeeks(semana)));
            }
        }
        return cargos;
    }

    /**
     * Si el alumno tiene alguna membresia a credito que ya paso su tope ({@code limiteEl}) de meses:
     * ese es el disparador del bloqueo del credito a plazo.
     */
    static boolean pasoElTope(List<MovimientoCredito> movimientos, LocalDate hoy) {
        if (movimientos == null) return false;
        for (MovimientoCredito m : movimientos) {
            if (m.isCancelado() || m.getTipo() != TipoMovimientoCredito.CARGO) continue;
            if (m.getPagoMembresiaId() == null || m.getLimiteEl() == null) continue;
            if (hoy.isAfter(m.getLimiteEl())) return true;
        }
        return false;
    }

    /**
     * Si el alumno tiene algun CARGO de PRODUCTO a plazo vencido (paso su viernes de {@code venceEl}).
     * Esto bloquea solo nuevo credito de productos (no el acceso).
     */
    static boolean tieneProductoVencido(List<MovimientoCredito> movimientos, LocalDate hoy) {
        if (movimientos == null) return false;
        for (MovimientoCredito m : movimientos) {
            if (m.isCancelado() || m.getTipo() != TipoMovimientoCredito.CARGO) continue;
            if (m.getVentaId() == null || m.getVenceEl() == null) continue; // solo producto a plazo
            if (hoy.isAfter(m.getVenceEl())) return true;
        }
        return false;
    }
}
