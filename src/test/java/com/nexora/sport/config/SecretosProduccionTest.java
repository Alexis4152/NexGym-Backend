package com.nexora.sport.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Hallazgo C2: en produccion no se arranca con secretos de desarrollo. */
class SecretosProduccionTest {

    private static final String JWT_BUENO = "k3Jx9-larga-y-aleatoria-para-produccion-0001";

    @Test
    void enDesarrolloAceptaLosValoresPorDefecto() {
        var s = new SecretosProduccion("dev", SecretosProduccion.JWT_DEV, SecretosProduccion.ENCRYPTION_DEV,
                "root123", "CambiaEsta123", false);
        assertDoesNotThrow(s::validar);
    }

    @Test
    void enProduccionRechazaLosValoresDeDesarrollo() {
        var s = new SecretosProduccion("prod", SecretosProduccion.JWT_DEV, SecretosProduccion.ENCRYPTION_DEV,
                "root123", "CambiaEsta123", false);
        IllegalStateException e = assertThrows(IllegalStateException.class, s::validar);
        assertTrue(e.getMessage().contains("APP_JWT_SECRET"));
        assertEquals(5, s.problemas().size());
    }

    @Test
    void enProduccionRechazaUnSecretoJwtCorto() {
        var s = new SecretosProduccion("prod", "corto", "llave-propia", "otra", "Admin-Real-2026", true);
        assertEquals(1, s.problemas().size());
    }

    @Test
    void enProduccionArrancaConSecretosPropios() {
        var s = new SecretosProduccion("prod", JWT_BUENO, "llave-propia", "otra", "Admin-Real-2026", true);
        assertDoesNotThrow(s::validar);
    }
}
