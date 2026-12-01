package com.nexora.sport.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Firma y vigencia del access token. */
class JwtTokenProviderTest {

    private static final String SECRETO = "secreto-de-pruebas-de-al-menos-32-bytes-0123456789";

    @Test
    void tokenValidoDevuelveElCorreo() {
        JwtTokenProvider p = new JwtTokenProvider(SECRETO, 30);
        String t = p.generateAccessToken("ana@gym.mx");
        assertTrue(p.isValid(t));
        assertEquals("ana@gym.mx", p.getEmailFromToken(t));
    }

    @Test
    void tokenFirmadoConOtraClaveNoEsValido() {
        String t = new JwtTokenProvider("otra-clave-distinta-de-al-menos-32-bytes-xxxxxxxx", 30).generateAccessToken("ana@gym.mx");
        assertFalse(new JwtTokenProvider(SECRETO, 30).isValid(t));
    }

    @Test
    void tokenAlteradoNoEsValido() {
        JwtTokenProvider p = new JwtTokenProvider(SECRETO, 30);
        String t = p.generateAccessToken("ana@gym.mx");
        String[] partes = t.split("\\.");
        // Cambia el "sub" por otro usuario conservando la firma original.
        String payloadFalso = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"admin@nexorasport.com\"}".getBytes());
        assertFalse(p.isValid(partes[0] + "." + payloadFalso + "." + partes[2]));
    }

    @Test
    void tokenSinFirmaAlgNoneNoEsValido() {
        String header = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes());
        String payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"admin@nexorasport.com\"}".getBytes());
        assertFalse(new JwtTokenProvider(SECRETO, 30).isValid(header + "." + payload + "."));
    }

    @Test
    void tokenVencidoNoEsValido() {
        JwtTokenProvider p = new JwtTokenProvider(SECRETO, -1);
        assertFalse(p.isValid(p.generateAccessToken("ana@gym.mx")));
    }
}
