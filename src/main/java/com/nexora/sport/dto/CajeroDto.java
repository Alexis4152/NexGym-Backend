package com.nexora.sport.dto;

/**
 * Para el filtro "Cajero" de Cortes de Caja y las listas de personas de caja (homologado con
 * DemoPV#CashierDto / #PersonDto).
 *
 * @param manejaCaja administrador, dueño o alguien con permiso de abrir caja: quienes pueden
 *                   aparecer como responsables de un gasto o retiro al recibir una caja (null
 *                   donde no aplica)
 */
public record CajeroDto(Long id, String nombre, Boolean manejaCaja) {
    public CajeroDto(Long id, String nombre) {
        this(id, nombre, null);
    }
}
