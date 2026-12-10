package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public record MembresiaDto(
        Long id,
        Long alumnoId,
        String alumnoNombre,
        /** Si el alumno tiene habilitada la opcion de credito (para bloquear ese metodo si no). */
        boolean alumnoCreditoAutorizado,
        Long planId,
        String planNombre,
        String tipoPlanSnapshot,
        Set<Long> disciplinaIds,
        Set<String> disciplinaNombres,
        LocalDate fechaInicio,
        LocalDate fechaFin,
        Integer numeroClasesContratadas,
        Integer clasesRestantes,
        BigDecimal precioOriginal,
        BigDecimal descuento,
        BigDecimal precioFinal,
        /** Price lock: precio congelado y hasta cuando sigue vigente (null = sin candado). */
        BigDecimal precioCongelado,
        LocalDate congeladoHasta,
        BigDecimal totalPagado,
        BigDecimal saldo,
        String estado,
        /** Null cuando la membresia no tiene fecha de vencimiento (POR_CLASES/PASE sin vigencia). */
        Long diasParaVencer,
        /** PROXIMA_A_VENCER, SALDO_PENDIENTE, PAGO_VENCIDO, CLASES_POR_AGOTARSE, AGOTADA (ver MembresiaService#calcularIndicadores). */
        List<String> indicadores,
        Long membresiaAnteriorId,
        boolean renovada,
        String suspendidaMotivo,
        String canceladaMotivo,
        /** Si es hoy: la membresia arranca en cuanto registre asistencia hoy (ver InicioMembresiaService). */
        LocalDate fechaInicioAnticipable,
        /** Por que no se puede renovar hoy; null = se puede (ver ReglaRenovacion). */
        String motivoNoRenovable
) {}
