package com.nexora.sport.dto;

import java.time.LocalDateTime;

/** Una fila de la bitacora de movimientos de inventario (pestaña "Movimientos"). */
public record MovimientoInventarioDto(
        Long id,
        Long articuloId,
        String articuloNombre,
        Long sucursalId,
        String sucursalNombre,
        String tipo,
        int stockAnterior,
        int stockNuevo,
        int delta,
        String razon,
        String usuarioNombre,
        LocalDateTime createdAt) {
}
