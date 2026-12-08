package com.nexora.sport.service;

import com.nexora.sport.model.Centro;

import java.util.regex.Pattern;

/**
 * Cascaron de marca compartido por TODOS los correos del sistema: encabezado con el logo y el
 * color de cada centro, tarjeta blanca con el cuerpo y pie con el contacto. Asi un correo se ve
 * representativo del centro que lo manda (su color), con un estilo unico y generico.
 *
 * Estilos en linea y tablas: es lo unico que respetan Gmail/Outlook. Todo dato capturado por
 * usuarios se escapa con {@link #esc}. El correo de bienvenida (ver {@link CorreoAcceso}) tiene
 * su propio armado por su contenido especifico; el resto usa esta plantilla.
 */
public final class CorreoPlantilla {

    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final String COLOR_DEFECTO = "#1c6690";

    /** Identidad del centro para pintar el correo. base = frontendUrl (resuelve el logo y si es https). */
    public record Marca(String centroNombre, String colorPrimario, String logoUrl,
                        String centroTelefono, String centroEmail, String base) {

        /** Marca del centro que manda el correo. */
        public static Marca de(Centro c, String base) {
            if (c == null) return plataforma(base);
            return new Marca(c.getNombre(), c.getColorPrimario(), c.getLogoUrl(),
                    c.getTelefono(), c.getEmailContacto(), base);
        }

        /** Correo de plataforma (sin centro): color por defecto, sin logo. */
        public static Marca plataforma(String base) {
            return new Marca("NexoraSport", null, null, null, null, base);
        }
    }

    private CorreoPlantilla() {}

    public static String color(Marca m) {
        return m.colorPrimario() != null && COLOR.matcher(m.colorPrimario()).matches() ? m.colorPrimario() : COLOR_DEFECTO;
    }

    /**
     * Envuelve {@code cuerpoHtml} en el cascaron de marca. {@code titulo} es el encabezado grande;
     * {@code preheader} es el texto de vista previa en la bandeja (oculto en el cuerpo).
     */
    public static String documento(Marca m, String titulo, String preheader, String cuerpoHtml) {
        String color = color(m);
        String base = m.base() == null ? "" : m.base().replaceAll("/+$", "");
        String centro = esc(m.centroNombre());
        // El logo solo si el sistema esta publicado (https): desde localhost el cliente de correo
        // no lo puede descargar y se veria una imagen rota.
        String logo = !vacio(m.logoUrl()) && base.startsWith("https://")
                ? (m.logoUrl().startsWith("http") ? m.logoUrl() : base + (m.logoUrl().startsWith("/") ? "" : "/") + m.logoUrl())
                : null;
        String encabezado = logo != null
                ? "<img src=\"" + esc(logo) + "\" alt=\"" + centro + "\" width=\"72\" height=\"72\" "
                  + "style=\"display:block;margin:0 auto 12px;width:72px;height:72px;border-radius:50%;background:#ffffff;object-fit:cover;border:3px solid rgba(255,255,255,0.6);\">"
                : "<div style=\"width:72px;height:72px;margin:0 auto 12px;border-radius:50%;background:rgba(255,255,255,0.18);"
                  + "color:#ffffff;font-size:32px;font-weight:800;line-height:72px;text-align:center;\">" + esc(inicial(m.centroNombre())) + "</div>";
        String contacto = contactoHtml(m);

        return "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + esc(titulo) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#eef2f7;font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1f2937;\">"
                + "<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">" + esc(preheader == null ? "" : preheader) + "</div>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#eef2f7;padding:32px 12px;\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;background:#ffffff;border-radius:16px;overflow:hidden;box-shadow:0 4px 24px rgba(15,23,42,0.08);\">"

                // Encabezado con la marca del centro
                + "<tr><td style=\"background:" + color + ";background-image:linear-gradient(135deg," + color + " 0%,#0b1324 140%);padding:36px 32px 30px;text-align:center;\">"
                + encabezado
                + "<div style=\"color:rgba(255,255,255,0.85);font-size:13px;letter-spacing:2px;text-transform:uppercase;font-weight:600;\">" + centro + "</div>"
                + "<h1 style=\"margin:8px 0 0;color:#ffffff;font-size:26px;line-height:1.25;font-weight:800;\">" + esc(titulo) + "</h1>"
                + "</td></tr>"

                // Cuerpo
                + "<tr><td style=\"padding:32px 32px 8px;\">" + cuerpoHtml + "</td></tr>"

                // Pie
                + "<tr><td style=\"background:#f8fafc;border-top:1px solid #e2e8f0;padding:20px 32px;text-align:center;font-size:12px;line-height:1.6;color:#64748b;\">"
                + (contacto.isEmpty() ? "" : "¿Dudas? Comunícate con <b>" + centro + "</b><br>" + contacto + "<br><br>")
                + "Este mensaje fue enviado por " + centro + "."
                + "</td></tr>"

                + "</table>"
                + "<div style=\"font-size:11px;color:#94a3b8;margin-top:16px;\">Enviado con NexoraSport</div>"
                + "</td></tr></table></body></html>";
    }

    // ----------------------------------------------------------------- bloques de cuerpo

    public static String parrafo(String html) {
        return "<p style=\"margin:0 0 16px;font-size:16px;line-height:1.6;\">" + html + "</p>";
    }

    public static String boton(Marca m, String texto, String url) {
        return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" align=\"center\" style=\"margin:4px auto 28px;\"><tr>"
                + "<td style=\"border-radius:10px;background:" + color(m) + ";\">"
                + "<a href=\"" + esc(url) + "\" target=\"_blank\" style=\"display:inline-block;padding:14px 36px;color:#ffffff;font-size:16px;font-weight:700;text-decoration:none;border-radius:10px;\">" + esc(texto) + "</a>"
                + "</td></tr></table>";
    }

    /** Caja resaltada con una etiqueta y un valor (p. ej. un dato, un folio, un codigo). */
    public static String cajaDato(Marca m, String etiqueta, String valorHtml) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;margin:8px 0 24px;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + "<div style=\"font-size:12px;color:#64748b;text-transform:uppercase;letter-spacing:1px;font-weight:600;margin-bottom:6px;\">" + esc(etiqueta) + "</div>"
                + valorHtml + "</td></tr></table>";
    }

    /** Aviso en amarillo (seguridad / nota importante). */
    public static String aviso(String html) {
        return "<div style=\"background:#fffbeb;border-left:4px solid #f59e0b;border-radius:8px;padding:12px 16px;font-size:13px;line-height:1.5;color:#78350f;margin-bottom:24px;\">" + html + "</div>";
    }

    // ----------------------------------------------------------------- utilidades

    private static String contactoHtml(Marca m) {
        StringBuilder c = new StringBuilder();
        if (!vacio(m.centroTelefono())) c.append("📞 ").append(esc(m.centroTelefono().trim()));
        if (!vacio(m.centroEmail())) {
            String e = esc(m.centroEmail().trim());
            c.append(c.length() > 0 ? " &nbsp;·&nbsp; " : "").append("✉️ <a href=\"mailto:").append(e).append("\" style=\"color:#475569;\">").append(e).append("</a>");
        }
        return c.toString();
    }

    private static String inicial(String nombre) {
        return vacio(nombre) ? "N" : nombre.trim().substring(0, 1).toUpperCase();
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }

    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(ch);
            }
        }
        return b.toString();
    }
}
