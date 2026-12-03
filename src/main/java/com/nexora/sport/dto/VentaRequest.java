package com.nexora.sport.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

public record VentaRequest(
        @Size(max = 150) String clienteNombre,
        @Email @Size(max = 150) String clienteEmail,
        @NotNull String metodoPago,
        @NotNull String tipoTicket,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuento,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal impuesto,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoRecibido,
        @Size(max = 300) String notas,
        @NotEmpty @Valid List<ItemRequest> items,
        /** metodoPago CREDITO: el QR escaneado del alumno -- o, si no lo trae, creditoAlumnoId con
         * creditoIdentificacionValidada = true (el cajero reviso su identificacion oficial) --, lo que deja y como lo paga.
         * En efectivo, montoRecibido es lo que entrega para ese pago. */
        @Size(max = 80) String creditoQr,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoAbono,
        String creditoMetodoAbono,
        Long creditoAlumnoId,
        Boolean creditoIdentificacionValidada
) {
    public record ItemRequest(
            @NotNull Long articuloId,
            @NotNull @Positive @Max(value = 9_999_999, message = "La cantidad máxima por producto es 9,999,999 piezas") Integer cantidad,
            @PositiveOrZero @DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2) @Digits(integer = Limites.DINERO_12_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuento
    ) {}
}
