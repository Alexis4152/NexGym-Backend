package com.nexora.sport.dto.auth;

import jakarta.validation.constraints.AssertTrue;

/** Las dos casillas de la pantalla de aceptación; si alguna llega en false, 400. */
public record AceptarTerminosRequest(
        @AssertTrue(message = "Debes aceptar los Términos y condiciones") boolean aceptaTerminos,
        @AssertTrue(message = "Debes confirmar que leíste el Aviso de privacidad") boolean aceptaAvisoPrivacidad
) {}
