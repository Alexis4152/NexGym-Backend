package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ReembolsoDto(
        Long id,
        Long personaId,
        String personaNombre,
        BigDecimal monto,
        String motivo,
        Long corteOrigenId,
        String estado,
        LocalDateTime createdAt,
        LocalDateTime pagadoEn,
        String pagoRegistradoPorNombre,
        /** CORTE (de una caja) o EXTERNO. */
        String origenPago,
        Long cortePagoId,
        String metodoExterno,
        String pagadoExternoPorNombre,
        String referencia,
        String comprobanteUrl
) {}
