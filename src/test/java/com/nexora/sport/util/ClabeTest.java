package com.nexora.sport.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClabeTest {

    @Test
    void revisaElDigitoVerificador() {
        assertTrue(Clabe.esValida("032180000118359719"));
        assertFalse(Clabe.esValida("032180000118359718"));
        assertFalse(Clabe.esValida("03218000011835971"));
        assertFalse(Clabe.esValida("03218000011835971a"));
        assertFalse(Clabe.esValida(null));
    }
}
