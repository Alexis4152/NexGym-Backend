package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Movimiento de efectivo en un corte abierto, o con la caja cerrada (un administrador: RETIRO,
 * FONDO o GASTO; un cajero, al recibir la caja: solo GASTO o RETIRO). Campos por tipo:
 *  - GASTO: concepto + categoriaId (categoria de EGRESO del libro de Caja); comprobante y
 *    personaId (quien hizo el gasto) opcionales.
 *  - RETIRO: destino (OTRO pide destinoOtro); personaId opcional (default: quien registra).
 *  - FONDO: concepto opcional.
 *  - PRESTAMO_SALIDA / PRESTAMO_ENTRADA: cajaContraparteId.
 *  - APORTE: personaId (quien puso el dinero) + concepto; genera un Reembolso pendiente.
 *  - REEMBOLSO: reembolsoId; monto, persona y concepto salen del propio reembolso.
 *  - restanteContado: solo con caja cerrada, si el admin conto lo que queda.
 */
public record MovimientoEfectivoRequest(
        @NotNull String tipo,
        @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal monto,
        @Size(max = 150) String concepto,
        Long personaId,
        String destino,
        @Size(max = 100) String referencia,
        @Size(max = 300) String comprobanteUrl,
        Long cajaContraparteId,
        Long categoriaId,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal restanteContado,
        Long reembolsoId,
        @Size(max = 100, message = "El destino no puede tener más de 100 caracteres") String destinoOtro
) {}
