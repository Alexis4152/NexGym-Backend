package com.nexora.sport.model;

/**
 * Causa con la que un administrador resuelve una diferencia de ENTREGA (lo que conto quien
 * recibio la caja vs lo que debia recibir). La diferencia nunca se borra: queda con su causa.
 * Homologado con DemoPV#HandoverResolution.
 */
public enum ResolucionEntrega {
    /** Fue un retiro que no se registro: se registra con su fecha real, marcado "registrado despues". */
    RETIRO_NO_REGISTRADO,
    /** Diferencia confirmada: si falto dinero se genera un Faltante a cargo de una persona. */
    FALTANTE,
    /** Se volvio a contar y el dinero si estaba. */
    ERROR_CONTEO
}
