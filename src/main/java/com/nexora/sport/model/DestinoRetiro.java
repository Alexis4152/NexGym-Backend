package com.nexora.sport.model;

/** A donde fue el efectivo de un retiro. Homologado con DemoPV#WithdrawalDestination. */
public enum DestinoRetiro {
    /** Entregado al dueño. */
    DUENO("Entregado al dueño"),
    /** Deposito bancario. */
    BANCO("Depósito bancario"),
    /** Caja fuerte. */
    CAJA_FUERTE("Caja fuerte"),
    /** Otro destino, escrito a mano (MovimientoEfectivo#destinoOtro). */
    OTRO("Otro");

    private final String etiqueta;

    DestinoRetiro(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Para mostrarlo o mandarlo por correo; en OTRO, lo que se escribio a mano. */
    public String describir(String otro) {
        return this == OTRO && otro != null && !otro.isBlank() ? otro : etiqueta;
    }
}
