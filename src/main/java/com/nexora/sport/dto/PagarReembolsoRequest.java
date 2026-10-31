package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Pago completo de un reembolso: origen CORTE (corteId: la caja abierta de la que sale) o
 * EXTERNO (metodo TRANSFERENCIA/EFECTIVO_EXTERNO, pagadoPorId opcional: default quien registra).
 */
public record PagarReembolsoRequest(
        @NotBlank(message = "Indica de dónde sale el dinero") String origen,
        Long corteId,
        String metodo,
        Long pagadoPorId,
        @Size(max = 100, message = "La referencia no puede tener más de 100 caracteres") String referencia,
        @Size(max = 300) String comprobanteUrl
) {}
