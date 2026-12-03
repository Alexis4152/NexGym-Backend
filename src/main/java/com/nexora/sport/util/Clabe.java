package com.nexora.sport.util;

/** CLABE interbancaria: 18 numeros, el ultimo es un digito verificador (detecta numeros mal capturados). */
public final class Clabe {

    private static final int[] PESOS = {3, 7, 1};

    private Clabe() {}

    public static boolean esValida(String clabe) {
        if (clabe == null || !clabe.matches("\\d{18}")) return false;
        int suma = 0;
        for (int i = 0; i < 17; i++) suma += ((clabe.charAt(i) - '0') * PESOS[i % 3]) % 10;
        return (10 - suma % 10) % 10 == clabe.charAt(17) - '0';
    }
}
