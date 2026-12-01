package com.nexora.sport.dto;

import java.math.BigDecimal;

/**
 * Un producto de una venta cancelada, para la subtabla de "Movimientos del turno" (homologado
 * con DemoPV#CutSaleItemRow). Al cancelar una venta en NexGym el stock siempre regresa al
 * inventario.
 */
public record ProductoCancelacionDto(String articuloNombre, int cantidad, BigDecimal precioUnitario, BigDecimal subtotal) {}
