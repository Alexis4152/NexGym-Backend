package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Pago total o abono a un faltante. Con metodo CAJA, corteId es el corte abierto al que entra el efectivo. */
public record PagoFaltanteRequest(
        @NotNull(message = "Captura el monto") @Positive(message = "Captura un monto mayor a cero")
        @DecimalMax(value = "9999999999.99", message = "El monto es demasiado grande")
        @Digits(integer = 10, fraction = 2, message = "Máximo 2 decimales") BigDecimal monto,
        @NotBlank(message = "Indica cómo paga") String metodo,
        Long corteId,
        @Size(max = 100, message = "La referencia no puede tener más de 100 caracteres") String referencia,
        @Size(max = 300) String comprobanteUrl
) {}
