package com.nexora.sport.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** AlumnoService#normalizarQr: lo que manda un lector USB con teclado en espanol debe encontrar al alumno. */
class NormalizarQrTest {

    private static final String UUID = "fd4d3a34-f208-414c-89b9-59636480ee7c";

    @ParameterizedTest
    @ValueSource(strings = {
            "fd4d3a34-f208-414c-89b9-59636480ee7c",       // tal cual
            "fd4d3a34'f208'414c'89b9'59636480ee7c",       // guion -> ' (teclado latinoamericano/espanol)
            "FD4D3A34'F208'414C'89B9'59636480EE7C",       // mayusculas (Bloq Mayus)
            "  fd4d3a34-f208-414c-89b9-59636480ee7c\n",   // espacios / Enter del lector
            "fd4d3a34?f208?414c?89b9?59636480ee7c",       // otro simbolo en lugar del guion
            "fd4d3a34f208414c89b959636480ee7c"            // sin guiones
    })
    void rearmaElUuidAunqueElLectorCambieLosGuiones(String leido) {
        assertEquals(UUID, AlumnoService.normalizarQr(leido));
    }

    @Test
    void siNoEsUnUuidSeBuscaTalCualSinEspacios() {
        assertEquals("CODIGO-123", AlumnoService.normalizarQr("  CODIGO-123 "));
    }

    @Test
    void nuloOVacioNoTruena() {
        assertEquals("", AlumnoService.normalizarQr(null));
        assertEquals("", AlumnoService.normalizarQr("   "));
    }
}
