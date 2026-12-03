package com.nexora.sport.util;

/** Telefono para comparar: sus ultimos 10 digitos, sin importar lada, espacios o guiones. */
public final class Telefono {

    private Telefono() {}

    /** null si no hay telefono. */
    public static String clave(String telefono) {
        String digitos = telefono == null ? "" : telefono.replaceAll("\\D", "");
        return digitos.isEmpty() ? null : digitos.substring(Math.max(0, digitos.length() - 10));
    }

    /** 10 digitos en Mexico y EE. UU.; en los demas paises al menos 7 (sin contar la lada). */
    public static boolean completo(String telefono) {
        if (telefono == null) return false;
        String t = telefono.trim();
        String local = t.replaceFirst("^\\+\\d{1,3}\\s+", "").replaceAll("\\D", "");
        boolean otroPais = t.startsWith("+") && !t.matches("^\\+(52|1)\\b.*");
        return local.length() >= (otroPais ? 7 : 10);
    }
}
