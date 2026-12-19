package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CorteCajaDto(
        Long id,
        Long usuarioId,
        String usuarioNombre,
        String sucursalNombre,
        String cerradoPorNombre,
        BigDecimal montoInicial,
        BigDecimal montoFinal,
        BigDecimal gastos,
        BigDecimal totalVentas,
        BigDecimal ventasEfectivo,
        BigDecimal ventasTarjeta,
        BigDecimal ventasTransferencia,
        BigDecimal ventasOtro,
        int totalTransacciones,
        int canceladas,
        BigDecimal totalCancelado,
        String estado,
        String notas,
        LocalDateTime abiertoEn,
        LocalDateTime cerradoEn,
        // ---- caja y entrega entre turnos (null en cortes anteriores a las cajas)
        Long cajaId,
        String cajaNombre,
        Long corteAnteriorId,
        String corteAnteriorUsuarioNombre,
        BigDecimal montoInicialEsperado,
        String metodoConteoRecibido,
        String notaRecepcion,
        String estadoEntrega,
        BigDecimal diferenciaEntrega,
        // ---- totales de membresias y movimientos
        BigDecimal membresiasEfectivo,
        BigDecimal membresiasTarjeta,
        BigDecimal membresiasTransferencia,
        BigDecimal membresiasOtro,
        Integer pagosMembresia,
        BigDecimal totalEntradas,
        BigDecimal totalRetiros,
        BigDecimal totalReembolsos,
        BigDecimal totalPrestamosSalida,
        BigDecimal totalDevoluciones,
        // ---- arqueo de cierre
        BigDecimal montoContado,
        BigDecimal diferenciaEfectivo,
        String metodoConteo,
        String contadoPorNombre,
        String evidenciaConteoUrl,
        String estadoArqueo,
        BigDecimal montoEntregado,
        // ---- resolucion de diferencias (fase 2)
        String resolucionEntrega,
        String entregaResueltaPorNombre,
        LocalDateTime entregaResueltaEn,
        String notaResolucionEntrega,
        String resolucionArqueo,
        String arqueoResueltoPorNombre,
        LocalDateTime arqueoResueltoEn,
        String notaResolucionArqueo,
        /** Diferencia real del turno (ver CorteCaja#getDiferenciaEfectivaArqueo). */
        BigDecimal diferenciaEfectivaArqueo,
        /** Sucursal de la caja del corte: el POS vende el inventario de esa sucursal. */
        Long cajaSucursalId,
        BigDecimal ventasCredito,
        BigDecimal abonosCreditoEfectivo,
        BigDecimal abonosCreditoTarjeta,
        BigDecimal abonosCreditoTransferencia,
        // ---- reporte de fin de dia (ver ReporteFinDiaService)
        /** true si ya entro en un fin de dia: se puede descargar o reenviar su reporte. */
        boolean finDiaDisponible,
        /** PENDIENTE | ENVIADO | FALLIDO; null si no esta ligado a un reporte guardado. */
        String finDiaEstado,
        /** MANUAL | PROGRAMADO | REENVIO */
        String finDiaDisparo,
        LocalDateTime finDiaEnviadoEn,
        LocalDateTime finDiaReenviadoEn,
        String finDiaError
) {}
