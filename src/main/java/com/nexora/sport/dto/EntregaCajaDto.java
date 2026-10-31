package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Una entrega de caja entre turnos (homologado con DemoPV#HandoverDto): de quien la cerro a quien la recibio. */
public record EntregaCajaDto(
        Long corteId,
        String cajaNombre,
        Long deCorteId,
        Long deUsuarioId,
        String deUsuarioNombre,
        LocalDateTime deCerradoEn,
        String aUsuarioNombre,
        LocalDateTime aAbiertoEn,
        BigDecimal esperado,
        /** Lo que conto quien recibio (el conteo original, aunque un "error de conteo" corrija despues el fondo). */
        BigDecimal recibido,
        BigDecimal diferencia,
        String estado,
        String metodoConteoRecibido,
        String notaRecepcion,
        String resolucion,
        String resueltaPorNombre,
        LocalDateTime resueltaEn,
        String notaResolucion,
        List<MovimientoEfectivoDto> movimientos,
        Long faltanteId,
        String faltantePersonaNombre
) {}
