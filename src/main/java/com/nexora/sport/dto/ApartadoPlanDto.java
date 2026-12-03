package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ApartadoPlanDto(
        Long id,
        String clienteNombre,
        String clienteTelefono,
        String clienteEmail,
        String notas,
        String estado,
        Long planId,
        String planNombre,
        BigDecimal precioPlan,
        BigDecimal montoAnticipo,
        LocalDateTime solicitadoEn,
        String convertidoPorNombre,
        LocalDateTime convertidoEn,
        String canceladoPorNombre,
        LocalDateTime canceladoEn,
        String motivoCancelacion,
        /** Alumno/membresia a los que quedo ligado al convertirse (null si sigue PENDIENTE). */
        Long alumnoId,
        String alumnoNombre,
        Long membresiaId,
        /** El cliente acepto en linea el aviso de horarios por tener otra membresia (null = no aplico). */
        LocalDateTime avisoCruceAceptadoEn,
        String metodoAnticipo,
        /** Comprobante que subio el cliente (opcional). */
        String comprobanteUrl,
        /** false: falta que alguien revise que el deposito llego. */
        boolean anticipoValidado,
        String anticipoValidadoPorNombre,
        LocalDateTime anticipoValidadoEn,
        boolean comprobanteMostrado
) {}
