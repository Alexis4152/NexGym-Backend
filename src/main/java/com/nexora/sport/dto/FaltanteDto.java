package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FaltanteDto(
        Long id,
        Long personaId,
        String personaNombre,
        BigDecimal monto,
        BigDecimal abonado,
        BigDecimal restante,
        String estado,
        /** ENTREGA (al recibir la caja) o CIERRE (arqueo). */
        String origen,
        String motivo,
        Long corteOrigenId,
        String cajaNombre,
        String creadoPorNombre,
        LocalDateTime createdAt
) {}
