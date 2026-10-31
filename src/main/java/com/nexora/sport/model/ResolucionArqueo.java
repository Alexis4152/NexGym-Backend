package com.nexora.sport.model;

/**
 * Causa con la que un administrador resuelve una diferencia del ARQUEO de cierre (lo contado
 * vs el esperado). Homologado con DemoPV#ArqueoResolution.
 */
public enum ResolucionArqueo {
    /** Falto dinero de verdad: se genera un Faltante a cargo de una persona. */
    FALTANTE,
    /** Sobro dinero de verdad: queda registrado (el dinero ya esta en la caja). */
    SOBRANTE,
    /** Se conto mal: si la caja sigue cerrada, se corrige su entrega pendiente. */
    ERROR_CONTEO
}
