package com.nexora.sport.service;

import java.util.regex.Pattern;

/**
 * Hallazgo G7: el comprobante de un movimiento de caja debe ser un archivo subido al sistema
 * (ruta que devuelve FileStorageService, p. ej. "/uploads/comprobantes/3/abc.png"). Antes se
 * aceptaba cualquier texto, y el frontend lo pinta como enlace: un "javascript:..." o una
 * pagina de phishing se abriria al revisar el corte. Ademas, un egreso con comprobante nace
 * aprobado, asi que un texto cualquiera servia para saltarse la aprobacion.
 */
public final class RutaComprobante {

    private static final Pattern RUTA_VALIDA = Pattern.compile("^/uploads/[A-Za-z0-9_-]+(/[A-Za-z0-9_.-]+)+$");

    private RutaComprobante() {}

    /** null si viene vacio; la ruta limpia si es valida; si no, IllegalArgumentException. */
    public static String normalizar(String valor) {
        if (valor == null || valor.isBlank()) return null;
        String ruta = valor.trim();
        if (!esValida(ruta)) {
            throw new IllegalArgumentException("El comprobante debe ser un archivo subido al sistema");
        }
        return ruta;
    }

    public static boolean esValida(String ruta) {
        return ruta != null && !ruta.contains("..") && RUTA_VALIDA.matcher(ruta).matches();
    }
}
