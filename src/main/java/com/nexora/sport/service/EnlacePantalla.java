package com.nexora.sport.service;

import java.text.Normalizer;
import java.util.Set;

/**
 * Enlace propio de cada pantalla de acceso (p. ej. "plaza" -> https://sistema/plaza). Va en la
 * raiz del sitio, asi que no puede chocar con las rutas del sistema.
 */
public final class EnlacePantalla {

    public static final int MIN = 3;
    public static final int MAX = 40;

    /** Rutas de primer nivel del frontend y del servidor: un enlace nunca puede llamarse asi. */
    static final Set<String> RESERVADOS = Set.of(
            "aceptar-terminos", "alumnos", "apartados", "arco", "asistencia", "aviso-de-privacidad", "caja",
            "catalogo-publico", "centro-info", "centros", "change-password", "clases", "compras", "correo-sistema",
            "cortes-caja", "creditos", "disciplinas", "disponibilidad", "dispositivos-acceso", "eliminar-cuenta",
            "forgot-password", "instalaciones", "instructores", "inventario", "kiosco", "login", "logout", "mantenimiento", "membresias",
            "mis-clases", "mis-solicitudes-arco", "notificaciones", "planes", "privacidad", "proveedores", "punto-venta",
            "reportes", "reset-password", "roles", "select-centro", "select-sucursal", "solicitudes-arco", "sucursales",
            "terminos", "tienda", "usuarios", "ventas", "api", "uploads", "assets", "static", "public", "admin",
            "index", "favicon", "robots", "acceso");

    private EnlacePantalla() {
    }

    /** "Sucursal Plaza Norte" -> "sucursal-plaza-norte": minusculas, sin acentos, solo letras, numeros y guiones. */
    public static String normalizar(String texto) {
        if (texto == null) return "";
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase()
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.length() > MAX ? s.substring(0, MAX).replaceAll("-+$", "") : s;
    }

    /** Mensaje de por que no sirve (o null si sirve), sin revisar si ya lo usa otra pantalla. */
    public static String problema(String enlace) {
        if (enlace.length() < MIN) return "El enlace debe tener al menos " + MIN + " letras o números";
        if (RESERVADOS.contains(enlace)) return "«" + enlace + "» es una página del sistema: elige otro enlace";
        return null;
    }
}
