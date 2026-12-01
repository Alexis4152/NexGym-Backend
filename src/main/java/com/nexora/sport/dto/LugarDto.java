package com.nexora.sport.dto;

import java.util.Set;

public record LugarDto(
        Long id,
        Long sucursalId,
        String sucursalNombre,
        String nombre,
        String direccion,
        String notas,
        Integer capacidadMaxima,
        boolean activo,
        Set<Long> disciplinaIds,
        Set<String> disciplinaNombres,
        boolean usaDireccionSucursal,
        String indicacion,
        /** Domicilio de la sucursal (para mostrarlo al elegir "el mismo de la sucursal"). */
        String sucursalDireccion,
        /** Donde esta, listo para mostrar: domicilio + indicacion. */
        String ubicacion
) {}
