package com.nexora.sport.dto;

import java.util.List;

/** Configuracion del reporte de fin de dia del centro y la lista efectiva de correos a la que llegaria hoy. */
public record DestinatariosReporteDto(
        List<Persona> duenos,
        boolean alDueno,
        List<Persona> usuarios,
        List<String> emails,
        List<String> efectivos,
        boolean puedeEditar
) {
    public record Persona(Long id, String nombre, String email) {}
}
