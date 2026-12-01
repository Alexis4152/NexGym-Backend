package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Venta o pago de membresia cancelado que se muestra en la tabla "Movimientos del turno" de un
 * corte (homologado con DemoPV#CancelledSaleRow y #NonCashRefundRow). No es un movimiento de
 * caja: el cobro simplemente deja de contar.
 *
 * @param tipo        VENTA o MEMBRESIA
 * @param porOtro     lo cancelo alguien distinto al cajero del turno (p. ej. un administrador)
 * @param deOtroTurno cobro con tarjeta o transferencia de un turno ya cerrado, cancelado durante
 *                    este turno por su cajero: solo informativo, no sale efectivo
 */
public record CancelacionCorteDto(
        String tipo,
        Long id,
        String descripcion,
        BigDecimal total,
        String metodoPago,
        LocalDateTime cobradoEn,
        LocalDateTime canceladaEn,
        String canceladaPorNombre,
        boolean porOtro,
        boolean deOtroTurno,
        Long corteOrigenId
) {}
