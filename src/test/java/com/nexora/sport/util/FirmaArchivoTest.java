package com.nexora.sport.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class FirmaArchivoTest {

    private static String de(byte[] b) {
        byte[] c = new byte[12];
        int n = Math.min(b.length, 12);
        System.arraycopy(b, 0, c, 0, n);
        return FirmaArchivo.detectar(c, n);
    }

    @Test
    void reconoceLosFormatosPermitidos() {
        assertEquals("image/jpeg", de(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00}));
        assertEquals("image/png", de(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}));
        assertEquals("image/webp", de("RIFF0000WEBPVP8".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("application/pdf", de("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void unArchivoRenombradoNoPasa() {
        assertNull(de("<?php echo 1;".getBytes(StandardCharsets.US_ASCII)));
        assertNull(de("<html><body>".getBytes(StandardCharsets.US_ASCII)));
        assertNull(de(new byte[]{(byte) 0xFF}));
    }
}
