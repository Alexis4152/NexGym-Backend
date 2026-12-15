package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Una linea de compra pendiente de ingresar al inventario: lo que el encargado ve en la seccion
 * "Faltantes por ingresar" de Inventario. pendiente = cantidad - cantidadIngresada.
 */
public record FaltanteIngresarDto(
        Long itemId,
        Long compraId,
        String proveedorNombre,
        Long sucursalId,
        String sucursalNombre,
        Long articuloId,
        String descripcion,
        int cantidad,
        int cantidadIngresada,
        int pendiente,
        BigDecimal costoUnitario,
        LocalDate fechaRealizada
) {}
