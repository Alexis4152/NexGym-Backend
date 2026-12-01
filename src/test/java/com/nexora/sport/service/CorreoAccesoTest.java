package com.nexora.sport.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Correo de bienvenida con el acceso al sistema. */
class CorreoAccesoTest {

    private CorreoAcceso.Datos datos(String nombre, String color, String logo, String url) {
        return new CorreoAcceso.Datos(nombre, "ana@gym.mx", "Recepción", "Ab12Cd34", "Gym <Centro>", color, logo,
                "777 123 4567", "contacto@gym.mx", url);
    }

    @Test
    void traeUsuarioContrasenaTemporalYLigaEnAmbasVersiones() {
        var c = CorreoAcceso.armar(datos("Ana López", "#ff0000", null, "https://app.gym.mx/"));
        for (String cuerpo : new String[]{c.texto(), c.html()}) {
            assertTrue(cuerpo.contains("ana@gym.mx"));
            assertTrue(cuerpo.contains("Ab12Cd34"));
            assertTrue(cuerpo.contains("https://app.gym.mx/login?email=ana%40gym.mx"));
        }
        assertTrue(c.html().contains("#ff0000"), "usa el color del centro");
        assertTrue(c.asunto().contains("Gym <Centro>"));
    }

    @Test
    void escapaLoCapturadoPorUsuarios() {
        var c = CorreoAcceso.armar(datos("<script>x</script>", "red;background:url(x)", null, "https://app.gym.mx"));
        assertFalse(c.html().contains("<script>"));
        assertTrue(c.html().contains("Gym &lt;Centro&gt;"));
        assertFalse(c.html().contains("url(x)"), "un color invalido no se inyecta en los estilos");
    }

    @Test
    void elLogoSoloSiElSistemaEstaPublicado() {
        assertTrue(CorreoAcceso.armar(datos("Ana", null, "/uploads/logo.png", "https://app.gym.mx"))
                .html().contains("https://app.gym.mx/uploads/logo.png"));
        assertFalse(CorreoAcceso.armar(datos("Ana", null, "/uploads/logo.png", "http://localhost:5174"))
                .html().contains("<img"));
    }
}
