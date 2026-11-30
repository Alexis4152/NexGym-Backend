package com.nexora.sport.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/** Limite de peticiones por clave (login, recuperar contrasena, tienda, enlace "Mis clases"). */
class LimiteSolicitudesTest {

    @Test
    void bloqueaAlPasarElMaximoEnLaVentana() {
        LimiteSolicitudes limite = new LimiteSolicitudes(3, Duration.ofMinutes(1));
        limite.registrar("login|1.2.3.4");
        limite.registrar("login|1.2.3.4");
        limite.registrar("login|1.2.3.4");
        assertThrows(IllegalStateException.class, () -> limite.registrar("login|1.2.3.4"));
    }

    @Test
    void cadaClaveTieneSuPropioCupo() {
        LimiteSolicitudes limite = new LimiteSolicitudes(1, Duration.ofMinutes(1));
        limite.registrar("login|1.1.1.1");
        assertDoesNotThrow(() -> limite.registrar("login|2.2.2.2"));
    }

    @Test
    void liberaCupoCuandoPasaLaVentana() throws InterruptedException {
        LimiteSolicitudes limite = new LimiteSolicitudes(1, Duration.ofMillis(50));
        limite.registrar("k");
        Thread.sleep(80);
        assertDoesNotThrow(() -> limite.registrar("k"));
    }
}
