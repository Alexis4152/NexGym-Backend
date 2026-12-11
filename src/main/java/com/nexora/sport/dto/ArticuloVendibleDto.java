package com.nexora.sport.dto;

/** Articulo vendible de un centro, minimo para seleccionarlo (p. ej. elegibles a credito a plazo).
 *  Los articulos son por sucursal: sucursalNombre ayuda a distinguir nombres repetidos. */
public record ArticuloVendibleDto(Long id, String nombre, String sucursalNombre) {}
