package com.nexora.sport.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** Hallazgo G7: el comprobante solo puede ser un archivo subido al sistema. */
class RutaComprobanteTest {

    @Test
    void aceptaLaRutaQueDevuelveLaSubida() {
        assertEquals("/uploads/cortes-comprobantes/3/4f1c2a9e-77aa.png",
                RutaComprobante.normalizar(" /uploads/cortes-comprobantes/3/4f1c2a9e-77aa.png "));
    }

    @Test
    void vacioEsSinComprobante() {
        assertNull(RutaComprobante.normalizar(null));
        assertNull(RutaComprobante.normalizar("   "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(document.cookie)",
            "https://phishing.example.com/login",
            "//evil.example.com/x.png",
            "/uploads/../application.properties",
            "/uploads/a/b.png?x=javascript:1",
            "/api/usuarios",
            "/uploads/"
    })
    void rechazaCualquierOtraCosa(String valor) {
        assertThrows(IllegalArgumentException.class, () -> RutaComprobante.normalizar(valor));
    }
}
