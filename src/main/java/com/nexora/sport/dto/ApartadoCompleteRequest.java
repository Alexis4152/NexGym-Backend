package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ApartadoCompleteRequest(
        @NotNull String metodoPago,
        @NotNull String tipoTicket,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoRecibido,
        @Email @Size(max = 150) String clienteEmail,
        /** metodoPago CREDITO: mismos campos que VentaRequest. */
        @Size(max = 80) String creditoQr,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoAbono,
        String creditoMetodoAbono,
        Long creditoAlumnoId,
        Boolean creditoIdentificacionValidada
) {}
