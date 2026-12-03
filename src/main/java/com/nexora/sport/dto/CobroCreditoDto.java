package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/**
 * Cobro a credito de una membresia (renovar o dar de alta un apartado): como se identifico al
 * alumno y lo que deja. recibido = lo que entrega si deja en efectivo.
 */
public record CobroCreditoDto(String qr, Boolean identificacionValidada, BigDecimal abono, String metodoAbono, BigDecimal recibido) {

    public BigDecimal deja() {
        return abono != null ? abono : BigDecimal.ZERO;
    }

    public boolean sinQr() {
        return qr == null || qr.isBlank();
    }
}
