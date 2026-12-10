package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalTime;

public record CentroDto(
        Long id,
        String nombre,
        String slugPublico,
        boolean catalogoPublicoActivo,
        String colorPrimario,
        String logoUrl,
        String telefono,
        String emailContacto,
        String direccion,
        /** null mientras el dueno no capture el domicilio estructurado. */
        DomicilioDto domicilio,
        boolean activo,
        boolean apartadosActivo,
        int horasApartadoDefault,
        BigDecimal montoMaximoDescuentoApartado,
        BigDecimal porcentajeMaximoDescuentoApartado,
        boolean permitirAccesoConAdeudo,
        int diasInactividadRiesgo,
        boolean notificacionesMembresiaActivo,
        boolean notificacionesClaseActivo,
        boolean notificacionesEmailActivo,
        boolean notificacionesInternoActivo,
        String notificacionesDiasAntesVencimiento,
        Integer notificacionesHorasAntesClase,
        LocalTime horaCierreAutomaticoCorte,
        /** Conteo ciego del corte de caja (ver Centro#conteoCiego). */
        boolean conteoCiego,
        /** false = opera de lunes a sabado; true = de lunes a domingo (ver Centro#operaDomingos). */
        boolean operaDomingos,
        boolean creditosActivo,
        java.math.BigDecimal creditoLimiteAlumno,
        java.math.BigDecimal creditoInteresVenta,
        java.math.BigDecimal creditoInteresDeuda,
        Integer creditoInteresDeudaDias,
        boolean apartadosPagoTarjeta,
        /** Maximo de sucursales activas (plan contratado); null = sin limite. */
        Integer limiteSucursales,
        /** Cuantas sucursales activas tiene hoy el centro (para mostrar "usadas de maximo"). */
        long sucursalesActivas,
        DatosTransferenciaDto transferencia
) {}
