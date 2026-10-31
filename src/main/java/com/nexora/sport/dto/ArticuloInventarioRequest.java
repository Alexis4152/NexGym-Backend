package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.Set;

public record ArticuloInventarioRequest(
        /** Solo tiene efecto para un actor sin sucursal activa fija (Dueno/SUPER_ADMIN en
         * vista "todas"): para un Encargado/Recepcion se ignora y se usa SIEMPRE su propia
         * sucursal activa (ver InventarioService#crear) -- nunca se confia en que el cliente
         * mande la sucursal correcta para un actor ya restringido. */
        Long sucursalId,
        Set<Long> categoriaIds,
        @NotBlank @Size(max = 150) String nombre,
        @NotNull String tipo,
        @Size(max = 80) String codigoBarras,
        @PositiveOrZero int stock,
        @PositiveOrZero int stockMinimo,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal costo,
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal precioVenta,
        boolean vendible,
        boolean reservable,
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) BigDecimal descuentoApartadoPorcentaje,
        Set<Long> disciplinaIds,
        /** Topes de descuento (ver TopeDescuento). Solo quien tiene DESCUENTOS_CONFIGURAR puede cambiarlos. */
        @PositiveOrZero @DecimalMax(value = Limites.DINERO_10_2, message = Limites.MSG_DINERO_10_2) @Digits(integer = Limites.DINERO_10_2_ENTEROS, fraction = 2, message = Limites.MSG_DECIMALES) BigDecimal descuentoMaximoMonto,
        @DecimalMin(value = "0", message = Limites.MSG_PORCENTAJE) @DecimalMax(value = Limites.PORCENTAJE_MAX, message = Limites.MSG_PORCENTAJE) BigDecimal descuentoMaximoPorcentaje
) {}
