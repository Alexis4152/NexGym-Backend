package com.nexora.sport.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Correo de bienvenida con el acceso al sistema (alta de usuario, cuenta de instructor y
 * "Reenviar acceso"). Se arma en dos versiones: HTML (con la marca del centro) y texto plano
 * para los clientes que no muestran HTML. Estilos en linea y tablas: es lo unico que respetan
 * Gmail/Outlook. Todo dato capturado por usuarios se escapa.
 */
public final class CorreoAcceso {

    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final String COLOR_DEFECTO = "#1c6690";

    public record Datos(String nombre, String email, String rol, String tempPassword,
                        String centroNombre, String colorPrimario, String logoUrl,
                        String centroTelefono, String centroEmail, String frontendUrl) {}

    public record Correo(String asunto, String texto, String html) {}

    private CorreoAcceso() {}

    public static Correo armar(Datos d) {
        String base = d.frontendUrl() == null ? "" : d.frontendUrl().replaceAll("/+$", "");
        String login = base + "/login";
        String enlace = login + "?email=" + URLEncoder.encode(d.email(), StandardCharsets.UTF_8);
        String asunto = "Te damos la bienvenida a " + d.centroNombre() + ": tu acceso al sistema";
        return new Correo(asunto, texto(d, enlace, login), html(d, enlace, login, base));
    }

    // Con acentos reales: sin ellos Gmail confunde el idioma (ver AuthService#solicitarReset).
    private static String texto(Datos d, String enlace, String login) {
        StringBuilder t = new StringBuilder()
                .append("¡Hola, ").append(d.nombre()).append("!\n\n")
                .append("Te damos la bienvenida a ").append(d.centroNombre()).append(". ")
                .append("Se creó tu cuenta en el sistema")
                .append(vacio(d.rol()) ? "" : " con el rol de " + d.rol()).append(".\n\n")
                .append("Entra al sistema aquí:\n").append(enlace).append("\n\n")
                .append("Usuario: ").append(d.email()).append("\n")
                .append("Contraseña temporal: ").append(d.tempPassword()).append("\n\n")
                .append("Primeros pasos:\n")
                .append("1. Abre el enlace de arriba.\n")
                .append("2. Inicia sesión con tu correo y la contraseña temporal.\n")
                .append("3. El sistema te pedirá crear tu contraseña nueva; a partir de ahí usarás esa.\n\n")
                .append("Por seguridad, la contraseña temporal solo sirve para tu primer acceso. ")
                .append("No la compartas con nadie.\n")
                .append("Si el enlace no abre, copia y pega en tu navegador: ").append(login).append("\n");
        String contacto = contactoTexto(d);
        if (!contacto.isEmpty()) t.append("\n¿Dudas? Comunícate con ").append(d.centroNombre()).append(": ").append(contacto).append("\n");
        return t.toString();
    }

    private static String html(Datos d, String enlace, String login, String base) {
        String color = d.colorPrimario() != null && COLOR.matcher(d.colorPrimario()).matches() ? d.colorPrimario() : COLOR_DEFECTO;
        String centro = esc(d.centroNombre());
        // El logo solo si el sistema esta publicado (https): desde localhost el cliente de correo
        // no lo puede descargar y se veria una imagen rota.
        String logo = !vacio(d.logoUrl()) && base.startsWith("https://")
                ? (d.logoUrl().startsWith("http") ? d.logoUrl() : base + (d.logoUrl().startsWith("/") ? "" : "/") + d.logoUrl())
                : null;
        String encabezado = logo != null
                ? "<img src=\"" + esc(logo) + "\" alt=\"" + centro + "\" width=\"72\" height=\"72\" "
                  + "style=\"display:block;margin:0 auto 12px;width:72px;height:72px;border-radius:50%;background:#ffffff;object-fit:cover;border:3px solid rgba(255,255,255,0.6);\">"
                : "<div style=\"width:72px;height:72px;margin:0 auto 12px;border-radius:50%;background:rgba(255,255,255,0.18);"
                  + "color:#ffffff;font-size:32px;font-weight:800;line-height:72px;text-align:center;\">" + esc(inicial(d.centroNombre())) + "</div>";
        String rol = vacio(d.rol()) ? "" : " con el rol de <b>" + esc(d.rol()) + "</b>";
        String contacto = contactoHtml(d);

        return "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + esc("Bienvenida a " + d.centroNombre()) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#eef2f7;font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1f2937;\">"
                // Texto de vista previa en la bandeja de entrada (oculto en el cuerpo).
                + "<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">Tu cuenta está lista. Aquí tienes tu usuario, tu contraseña temporal y el enlace para entrar.</div>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#eef2f7;padding:32px 12px;\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;background:#ffffff;border-radius:16px;overflow:hidden;box-shadow:0 4px 24px rgba(15,23,42,0.08);\">"

                // Encabezado con la marca del centro
                + "<tr><td style=\"background:" + color + ";background-image:linear-gradient(135deg," + color + " 0%,#0b1324 140%);padding:36px 32px 30px;text-align:center;\">"
                + encabezado
                + "<div style=\"color:rgba(255,255,255,0.85);font-size:13px;letter-spacing:2px;text-transform:uppercase;font-weight:600;\">" + centro + "</div>"
                + "<h1 style=\"margin:8px 0 0;color:#ffffff;font-size:28px;line-height:1.25;font-weight:800;\">¡Te damos la bienvenida, " + esc(primerNombre(d.nombre())) + "!</h1>"
                + "</td></tr>"

                // Cuerpo
                + "<tr><td style=\"padding:32px 32px 8px;\">"
                + "<p style=\"margin:0 0 16px;font-size:16px;line-height:1.6;\">Hola <b>" + esc(d.nombre()) + "</b>, nos da gusto que formes parte del equipo de <b>" + centro + "</b>. "
                + "Ya creamos tu cuenta en el sistema" + rol + ". Estos son tus datos para entrar:</p>"

                // Datos de acceso
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;margin:8px 0 24px;\">"
                + fila("Usuario", "<span style=\"font-size:15px;color:#0f172a;word-break:break-all;\">" + esc(d.email()) + "</span>", true)
                + fila("Contraseña temporal", "<span style=\"font-family:Consolas,'Courier New',monospace;font-size:20px;font-weight:700;letter-spacing:2px;color:#0f172a;"
                        + "background:#ffffff;border:1px dashed " + color + ";border-radius:8px;padding:6px 12px;display:inline-block;\">" + esc(d.tempPassword()) + "</span>", false)
                + "</table>"

                // Boton
                + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" align=\"center\" style=\"margin:0 auto 28px;\"><tr>"
                + "<td style=\"border-radius:10px;background:" + color + ";\">"
                + "<a href=\"" + esc(enlace) + "\" target=\"_blank\" style=\"display:inline-block;padding:14px 36px;color:#ffffff;font-size:16px;font-weight:700;text-decoration:none;border-radius:10px;\">Entrar al sistema</a>"
                + "</td></tr></table>"

                // Pasos
                + "<p style=\"margin:0 0 12px;font-size:15px;font-weight:700;color:#0f172a;\">Tus primeros pasos</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-bottom:24px;\">"
                + paso(color, "1", "Da clic en <b>Entrar al sistema</b>; tu correo ya aparecerá escrito.")
                + paso(color, "2", "Escribe la <b>contraseña temporal</b> de arriba.")
                + paso(color, "3", "El sistema te pedirá crear tu <b>contraseña nueva</b>. A partir de ahí usarás esa.")
                + "</table>"

                // Aviso de seguridad
                + "<div style=\"background:#fffbeb;border-left:4px solid #f59e0b;border-radius:8px;padding:12px 16px;font-size:13px;line-height:1.5;color:#78350f;margin-bottom:24px;\">"
                + "🔒 La contraseña temporal solo sirve para tu primer acceso. No la compartas con nadie; el personal de " + centro + " nunca te la pedirá."
                + "</div>"

                + "<p style=\"margin:0 0 24px;font-size:12px;line-height:1.5;color:#64748b;\">¿El botón no funciona? Copia y pega este enlace en tu navegador:<br>"
                + "<a href=\"" + esc(login) + "\" style=\"color:" + color + ";word-break:break-all;\">" + esc(login) + "</a></p>"
                + "</td></tr>"

                // Pie
                + "<tr><td style=\"background:#f8fafc;border-top:1px solid #e2e8f0;padding:20px 32px;text-align:center;font-size:12px;line-height:1.6;color:#64748b;\">"
                + (contacto.isEmpty() ? "" : "¿Dudas? Comunícate con <b>" + centro + "</b><br>" + contacto + "<br><br>")
                + "Recibiste este correo porque se creó una cuenta con tu dirección en " + centro + ".<br>"
                + "Si no la esperabas, puedes ignorar este mensaje."
                + "</td></tr>"

                + "</table>"
                + "<div style=\"font-size:11px;color:#94a3b8;margin-top:16px;\">Enviado con NexoraSport</div>"
                + "</td></tr></table></body></html>";
    }

    private static String fila(String etiqueta, String valor, boolean separador) {
        return "<tr><td style=\"padding:16px 20px;" + (separador ? "border-bottom:1px solid #e2e8f0;" : "") + "\">"
                + "<div style=\"font-size:12px;color:#64748b;text-transform:uppercase;letter-spacing:1px;font-weight:600;margin-bottom:6px;\">" + etiqueta + "</div>"
                + valor + "</td></tr>";
    }

    private static String paso(String color, String numero, String texto) {
        return "<tr><td width=\"36\" valign=\"top\" style=\"padding:0 12px 12px 0;\">"
                + "<div style=\"width:28px;height:28px;border-radius:50%;background:" + color + ";color:#ffffff;font-size:14px;font-weight:700;line-height:28px;text-align:center;\">" + numero + "</div>"
                + "</td><td valign=\"top\" style=\"padding:4px 0 12px;font-size:14px;line-height:1.5;color:#334155;\">" + texto + "</td></tr>";
    }

    private static String contactoTexto(Datos d) {
        StringBuilder c = new StringBuilder();
        if (!vacio(d.centroTelefono())) c.append("Tel. ").append(d.centroTelefono().trim());
        if (!vacio(d.centroEmail())) c.append(c.length() > 0 ? " · " : "").append(d.centroEmail().trim());
        return c.toString();
    }

    private static String contactoHtml(Datos d) {
        StringBuilder c = new StringBuilder();
        if (!vacio(d.centroTelefono())) c.append("📞 ").append(esc(d.centroTelefono().trim()));
        if (!vacio(d.centroEmail())) {
            String e = esc(d.centroEmail().trim());
            c.append(c.length() > 0 ? " &nbsp;·&nbsp; " : "").append("✉️ <a href=\"mailto:").append(e).append("\" style=\"color:#475569;\">").append(e).append("</a>");
        }
        return c.toString();
    }

    private static String primerNombre(String nombre) {
        if (vacio(nombre)) return "";
        return nombre.trim().split("\\s+")[0];
    }

    private static String inicial(String nombre) {
        return vacio(nombre) ? "N" : nombre.trim().substring(0, 1).toUpperCase();
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }

    static String esc(String s) {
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
