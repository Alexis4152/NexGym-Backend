package com.nexora.sport.util;

/**
 * Tipo REAL de un archivo subido a partir de su firma binaria (homologado con
 * DemoPV#ImageContentValidator, mas PDF para comprobantes y documentos).
 *
 * El Content-Type del multipart y la extension los controla el cliente: un .php o .html
 * renombrado a foto.jpg llega con "image/jpeg" si asi lo manda. Lo unico que no se puede
 * falsificar sin dejar de ser una imagen/PDF real son sus primeros bytes, asi que se valida
 * contra ellos y la extension con la que se guarda sale de aqui, no del cliente.
 */
public final class FirmaArchivo {

    private FirmaArchivo() {
    }

    /**
     * @param cabecera primeros bytes del archivo (al menos 12 para reconocer WEBP)
     * @param leidos   cuantos bytes de la cabecera son validos
     * @return "image/jpeg", "image/png", "image/webp", "application/pdf" o null si no coincide
     */
    public static String detectar(byte[] cabecera, int leidos) {
        if (leidos >= 3 && (cabecera[0] & 0xFF) == 0xFF && (cabecera[1] & 0xFF) == 0xD8 && (cabecera[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (leidos >= 8 && (cabecera[0] & 0xFF) == 0x89 && cabecera[1] == 'P' && cabecera[2] == 'N' && cabecera[3] == 'G'
                && cabecera[4] == 0x0D && cabecera[5] == 0x0A && cabecera[6] == 0x1A && cabecera[7] == 0x0A) {
            return "image/png";
        }
        if (leidos >= 12 && cabecera[0] == 'R' && cabecera[1] == 'I' && cabecera[2] == 'F' && cabecera[3] == 'F'
                && cabecera[8] == 'W' && cabecera[9] == 'E' && cabecera[10] == 'B' && cabecera[11] == 'P') {
            return "image/webp";
        }
        if (leidos >= 5 && cabecera[0] == '%' && cabecera[1] == 'P' && cabecera[2] == 'D' && cabecera[3] == 'F' && cabecera[4] == '-') {
            return "application/pdf";
        }
        return null;
    }
}
