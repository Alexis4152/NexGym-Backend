package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalTime;

public record CentroRequest(
        @NotBlank @Size(max = 150) String nombre,
        @Size(max = 80) String slugPublico,
        Boolean catalogoPublicoActivo,
        @Size(max = 9) String colorPrimario,
        @Size(max = 30) String telefono,
        @Email @Size(max = 150) String emailContacto,
        /** Obligatorio al guardar la configuracion del centro (CentroService#actualizar); al
         * crear el centro (SUPER_ADMIN, solo con nombre) aun no se pide. */
        @Valid DomicilioDto domicilio,
        Boolean apartadosActivo,
        Integer horasApartadoDefault,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal montoMaximoDescuentoApartado,
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) BigDecimal porcentajeMaximoDescuentoApartado,
        Boolean permitirAccesoConAdeudo,
        Integer diasInactividadRiesgo,
        Boolean notificacionesMembresiaActivo,
        Boolean notificacionesClaseActivo,
        Boolean notificacionesEmailActivo,
        Boolean notificacionesInternoActivo,
        @Size(max = 60) String notificacionesDiasAntesVencimiento,
        Integer notificacionesHorasAntesClase,
        LocalTime horaCierreAutomaticoCorte,
        Boolean conteoCiego,
        Boolean operaDomingos,
        /** Modulo de creditos (fiado). Al mandarlo se fija tambien creditoLimiteAlumno (null = sin limite). */
        Boolean creditosActivo,
        @jakarta.validation.constraints.PositiveOrZero
        @jakarta.validation.constraints.DecimalMax(value = Limites.DINERO_12_2, message = Limites.MSG_DINERO_12_2)
        java.math.BigDecimal creditoLimiteAlumno,
        /** Interes (%) por compra a credito y por deuda; null o 0 = no se cobra. */
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) @Digits(integer = 3, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoInteresVenta,
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) @Digits(integer = 3, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoInteresDeuda,
        @Min(value = 1, message = "Debe ser al menos 1 día") @Max(value = 365, message = "Máximo 365 días") Integer creditoInteresDeudaDias,
        /** Credito a plazo (regimen aparte): toggle, mora semanal, plazos (meses) y planes/articulos elegibles. */
        Boolean creditoPlazosActivo,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal creditoMoraSemanal,
        @Min(value = 1, message = "Debe ser al menos 1 mes") @Max(value = 24, message = "Máximo 24 meses") Integer creditoMembresiaPlazoMeses,
        @Min(value = 1, message = "Debe ser al menos 1 mes") @Max(value = 24, message = "Máximo 24 meses") Integer creditoMembresiaPlazoMaxMeses,
        /** Dia limite de pago de productos a credito: name() de DayOfWeek (MONDAY..SUNDAY). null = no cambia. */
        String creditoProductoDiaPago,
        Boolean creditoPlazosTodosPlanes,
        Boolean creditoPlazosTodosArticulos,
        java.util.Set<Long> creditoPlanIds,
        java.util.Set<Long> creditoArticuloIds,
        /** Solo SUPER_ADMIN. */
        Boolean apartadosPagoTarjeta,
        /** Maximo de sucursales activas del centro (plan contratado). Solo SUPER_ADMIN; null = sin limite. */
        @Min(value = 1, message = "El límite de sucursales debe ser al menos 1") Integer limiteSucursales,
        /** Cuenta para anticipos por transferencia; solo el Dueño. null = no cambia nada de ella. */
        @Valid DatosTransferenciaDto transferencia
) {}
