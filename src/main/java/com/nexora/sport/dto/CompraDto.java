package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CompraDto(
        Long id,
        Long proveedorId,
        String proveedorNombre,
        String estado,
        LocalDate fechaPlaneada,
        LocalDate fechaRealizada,
        BigDecimal total,
        String notas,
        String metodoPago,
        Boolean efectivoDeCaja,
        Long cajaId,
        String cajaNombre,
        List<CompraItemDto> items
) {
    public record CompraItemDto(Long id, Long articuloId, Long sucursalId, String sucursalNombre,
                                String descripcion, int cantidad, int cantidadIngresada,
                                BigDecimal costoUnitario) {}
}
