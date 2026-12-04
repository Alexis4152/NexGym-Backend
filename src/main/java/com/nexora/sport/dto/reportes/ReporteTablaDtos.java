package com.nexora.sport.dto.reportes;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Catalogo de "Reportes detallados" (estilo nexora-corporacion: ReportService). Cada reporte declara
 * su BASE (que cuenta y que no), sus columnas y sus filas; la exportacion (Excel/CSV/PDF) usa
 * exactamente las mismas filas que la pantalla, asi nunca exporta mas de lo que el usuario ve.
 */
public final class ReporteTablaDtos {
    private ReporteTablaDtos() {}

    /**
     * formato: text | enum (valor de un enum; el front lo traduce) | date | datetime | money | count |
     * number | percent | auto (el formato viene en la propia fila, llave "_formato").
     * total: si se suma en las tarjetas de totales (solo tiene sentido en money/count aditivos).
     */
    public record Columna(String key, String label, String formato, boolean total) {}

    public record ReporteDef(String tipo, String titulo, String grupo, String base, boolean usaPeriodo, boolean usaSucursal) {}

    public record Total(String key, String label, Object value, String formato) {}

    /** kind: bar | line | hbar. points: [{label, values:[...]}], una serie por valor. */
    public record Grafica(String kind, String formato, List<String> series, List<Map<String, Object>> points) {}

    public record ReporteTabla(String tipo, String titulo, String grupo, String base, LocalDate from, LocalDate to,
                               boolean usaPeriodo, boolean usaSucursal, String sucursalNombre, List<Columna> columnas,
                               List<Map<String, Object>> filas, List<Total> totales, Grafica grafica, List<String> notas) {}
}
