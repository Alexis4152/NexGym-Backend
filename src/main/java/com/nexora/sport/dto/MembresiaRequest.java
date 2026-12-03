package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

public record MembresiaRequest(
        @NotNull Long alumnoId,
        @NotNull Long planId,
        /** Disciplinas elegidas de entre las permitidas por el plan (vacio si el plan no restringe o es accesoCompleto). */
        Set<Long> disciplinaIds,
        /** Por defecto hoy; en una renovacion anticipada/tardia se recalcula (ver MembresiaService#renovar). */
        LocalDate fechaInicio,
        /** Descuento sobre plan.precio; el total contratado (precioFinal) se calcula en el servidor. */
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuento,
        /** Pago inicial opcional (0/null = queda toda la deuda como saldo, solo permitido si el plan permite abonos). */
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoPagoInicial,
        String metodoPago,
        /** Sucursal donde prefiere tomar clases (regla de inicio por clase disponible hoy). Null = la del alumno. */
        Long sucursalPreferidaId,
        /** Recepcion le advirtio al alumno lo de los horarios; obligatorio si ya tiene otra membresia vigente. */
        Boolean aceptaAvisoCruce,
        /** Solo con metodoPago CREDITO; mismo significado que en MembresiaRenovarRequest. */
        @Size(max = 80) String creditoQr,
        Boolean creditoIdentificacionValidada,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoAbono,
        String creditoMetodoAbono
) {
    public CobroCreditoDto credito() {
        return new CobroCreditoDto(creditoQr, creditoIdentificacionValidada, creditoAbono, creditoMetodoAbono, montoPagoInicial);
    }
}
