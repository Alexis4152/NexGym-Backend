package com.nexora.sport.dto;

/**
 * Topes de los campos numericos de entrada, alineados a las columnas de la base (homologado con
 * DemoPV, que los pone en cada DTO): sin ellos un valor mayor pasa la validacion y truena al
 * guardar con "numeric field overflow" de PostgreSQL. Los de texto van directo como @Size(max)
 * con el length de la columna.
 */
public final class Limites {

    private Limites() {}

    /** NUMERIC(10,2): montos de planes, membresias, pagos, articulos, compras, egresos. */
    public static final String DINERO_10_2 = "99999999.99";
    public static final int DINERO_10_2_ENTEROS = 8;

    /** NUMERIC(12,2): ventas, apartados, cortes y movimientos de efectivo. */
    public static final String DINERO_12_2 = "9999999999.99";
    public static final int DINERO_12_2_ENTEROS = 10;

    /** NUMERIC(5,2) usado como porcentaje. */
    public static final String PORCENTAJE_MAX = "100";

    public static final String MSG_DINERO_10_2 = "No puede ser mayor a $99,999,999.99";
    public static final String MSG_DINERO_12_2 = "No puede ser mayor a $9,999,999,999.99";
    public static final String MSG_DECIMALES = "Máximo 2 decimales";
    public static final String MSG_PORCENTAJE = "Debe estar entre 0 y 100";
}
