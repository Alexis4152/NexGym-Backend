package com.nexora.sport.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Resolver una diferencia de entrega. FALTANTE con diferencia negativa pide responsableId;
 * RETIRO_NO_REGISTRADO pide monto y destino (personaId y ocurridoEn opcionales).
 */
public record ResolverEntregaRequest(
        @NotBlank(message = "Indica qué pasó") String resolucion,
        @NotBlank(message = "La nota es obligatoria") @Size(max = 200, message = "La nota no puede tener más de 200 caracteres") String nota,
        Long responsableId,
        @DecimalMax(value = "9999999999.99", message = "El monto es demasiado grande")
        @Digits(integer = 10, fraction = 2, message = "Máximo 2 decimales") BigDecimal monto,
        LocalDateTime ocurridoEn,
        Long personaId,
        String destino,
        @Size(max = 100, message = "El destino no puede tener más de 100 caracteres") String destinoOtro
) {}
