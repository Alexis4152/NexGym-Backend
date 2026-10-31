package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PagoFaltanteDto(
        Long id,
        BigDecimal monto,
        String metodo,
        /** Corte al que entro el efectivo (solo metodo CAJA). */
        Long corteId,
        String referencia,
        String comprobanteUrl,
        String registradoPorNombre,
        LocalDateTime createdAt
) {}
