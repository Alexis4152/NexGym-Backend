package com.nexora.sport.service;

import com.nexora.sport.util.Telefono;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class TelefonoTest {

    @ParameterizedTest
    @ValueSource(strings = {"555 301 0010", "+52 5553010010", "(555) 301-0010", "5553010010"})
    void elMismoNumeroEscritoDistintoEsElMismo(String t) {
        assertEquals("5553010010", Telefono.clave(t));
        assertTrue(Telefono.completo(t));
    }

    @Test
    void vacioEIncompleto() {
        assertNull(Telefono.clave(null));
        assertNull(Telefono.clave("  "));
        assertFalse(Telefono.completo("+52 555301001"));
        assertFalse(Telefono.completo("555301001"));
        assertTrue(Telefono.completo("+502 12345678"));
    }
}
