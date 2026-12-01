package com.nexora.sport.model;

/** Como lee el QR un dispositivo de acceso. Lo elige el centro; el alumno no ve la opcion. */
public enum ModoLectura {
    /** Lector de QR fisico (USB): la pantalla solo dice "Acerca tu código QR". */
    LECTOR,
    /** La camara del equipo: la pantalla muestra la imagen de la camara. */
    CAMARA
}
