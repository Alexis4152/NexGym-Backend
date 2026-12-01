package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MovimientoEfectivoDto(
        Long id,
        String tipo,
        boolean salida,
        BigDecimal monto,
        String concepto,
        Long personaId,
        String personaNombre,
        String destino,
        String referencia,
        String comprobanteUrl,
        String cajaContraparteNombre,
        Long corteCajaId,
        String registradoPorNombre,
        LocalDateTime createdAt,
        LocalDateTime ocurridoEn,
        boolean registradoDespues,
        BigDecimal restanteEsperado,
        BigDecimal restanteContado,
        Long movimientoFinancieroId,
        /** En OTRO, el destino escrito a mano. */
        String destinoOtro,
        /** DEVOLUCION: la venta o el pago de membresia devuelto. */
        Long ventaId,
        Long pagoMembresiaId,
        Long registradoPorId
) {}
