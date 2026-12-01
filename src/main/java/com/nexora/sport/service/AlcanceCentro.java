package com.nexora.sport.service;

import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Centro;

/**
 * Regla de aislamiento entre centros: un registro buscado por id solo se puede leer o
 * modificar si es del centro de quien hace la operacion (TenantScope#scopeId). Si no lo es,
 * se responde igual que si no existiera, para no revelar ids de otros centros.
 */
public final class AlcanceCentro {

    private AlcanceCentro() {}

    public static void exigir(Centro centroDelRegistro, Long centroId, String noEncontrado) {
        if (centroDelRegistro == null || centroId == null || !centroId.equals(centroDelRegistro.getId())) {
            throw new ResourceNotFoundException(noEncontrado);
        }
    }
}
