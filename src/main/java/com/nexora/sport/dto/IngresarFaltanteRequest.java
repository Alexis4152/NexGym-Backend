package com.nexora.sport.dto;

import jakarta.validation.constraints.Positive;

/**
 * Peticion para ingresar al inventario parte (o todo) de una linea de compra pendiente.
 * La cantidad es la realmente recibida: puede ser menor al pendiente (ingreso en tandas) o mayor.
 */
public record IngresarFaltanteRequest(
        @Positive(message = "La cantidad a ingresar debe ser mayor a cero") int cantidad,
        String razon
) {}
