package com.nexora.sport.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.Columna;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.ReporteTabla;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.Total;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Exporta un {@link ReporteTabla} tal cual se ve en pantalla (mismas filas, mismas columnas) a Excel,
 * CSV o PDF. Los textos van en español. En CSV/Excel las celdas de texto que empiezan con = + - @ se
 * neutralizan para que no se ejecuten como formula al abrir el archivo (CSV injection).
 */
@Service
public class ReporteExportService {

    public record Archivo(byte[] bytes, String contentType, String nombre) {}

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Locale MX = Locale.forLanguageTag("es-MX");

    /** Valores de enums que llegan crudos en las filas (ACTIVA, EFECTIVO, MIERCOLES...) a texto legible. */
    private static final Map<String, String> ENUMS = Map.ofEntries(
            Map.entry("MIERCOLES", "Miércoles"), Map.entry("SABADO", "Sábado"), Map.entry("RENOVACION", "Renovación"),
            Map.entry("TARDIA", "Tardía"), Map.entry("SI", "Sí"), Map.entry("CREDITO", "Crédito"),
            Map.entry("SIN_METODO", "Sin método"), Map.entry("NINGUNA", "Sin diferencia"), Map.entry("OK", "Cuadró"),
            Map.entry("DIFERENCIA", "Con diferencia"));

    public Archivo exportar(ReporteTabla r, String formato) {
        String base = "reporte-" + r.tipo() + "-" + r.from() + "-a-" + r.to();
        try {
            return switch (formato == null ? "" : formato.toLowerCase()) {
                case "xlsx" -> new Archivo(xlsx(r), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", base + ".xlsx");
                case "csv" -> new Archivo(csv(r), "text/csv; charset=UTF-8", base + ".csv");
                case "pdf" -> new Archivo(pdf(r), "application/pdf", base + ".pdf");
                default -> throw new IllegalArgumentException("Formato no soportado (usa xlsx, csv o pdf)");
            };
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el archivo", e);
        }
    }

    // ------------------------------------------------------------------ textos

    static String enumLegible(Object v) {
        if (v == null) return "";
        String s = v.toString();
        if (ENUMS.containsKey(s)) return ENUMS.get(s);
        if (!s.equals(s.toUpperCase()) || s.isBlank()) return s; // ya es texto normal (p. ej. un concepto)
        String t = s.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static String formatoDe(Columna c, Map<String, Object> fila) {
        if ("auto".equals(c.formato())) {
            Object f = fila.get("_formato");
            return f == null ? "number" : f.toString();
        }
        return c.formato();
    }

    private static String texto(Object v, String formato) {
        if (v == null) return "";
        return switch (formato) {
            case "date" -> v instanceof LocalDate d ? d.format(FECHA) : v.toString();
            case "datetime" -> v instanceof LocalDateTime d ? d.format(FECHA_HORA) : v instanceof LocalDate d ? d.format(FECHA) : v.toString();
            case "money" -> NumberFormat.getCurrencyInstance(MX).format(new BigDecimal(v.toString()));
            case "percent" -> new BigDecimal(v.toString()).stripTrailingZeros().toPlainString() + "%";
            case "count", "number" -> new BigDecimal(v.toString()).stripTrailingZeros().toPlainString();
            case "enum" -> enumLegible(v);
            default -> v.toString();
        };
    }

    private static String subtitulo(ReporteTabla r) {
        StringBuilder sb = new StringBuilder();
        if (r.usaPeriodo()) sb.append("Periodo ").append(r.from().format(FECHA)).append(" a ").append(r.to().format(FECHA));
        else sb.append("Al ").append(LocalDate.now().format(FECHA));
        if (r.sucursalNombre() != null) sb.append(" · Sucursal ").append(r.sucursalNombre());
        return sb.toString();
    }

    /** Neutraliza formulas en CSV/Excel (texto que empieza con = + - @ o tabulador/retorno). */
    private static String seguro(String s) {
        if (s.isEmpty()) return s;
        char c = s.charAt(0);
        return (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r') ? "'" + s : s;
    }

    // ------------------------------------------------------------------ CSV

    private byte[] csv(ReporteTabla r) {
        StringBuilder sb = new StringBuilder("﻿"); // BOM: Excel abre los acentos bien
        List<Columna> cols = r.columnas();
        sb.append(String.join(",", cols.stream().map(c -> celdaCsv(c.label())).toList())).append("\r\n");
        for (Map<String, Object> fila : r.filas()) {
            for (int i = 0; i < cols.size(); i++) {
                if (i > 0) sb.append(',');
                Columna c = cols.get(i);
                Object v = fila.get(c.key());
                String f = formatoDe(c, fila);
                // Numeros crudos (sin $ ni separadores) para que se puedan sumar al abrir el archivo.
                boolean numero = v instanceof Number && ("money".equals(f) || "count".equals(f) || "number".equals(f) || "percent".equals(f));
                sb.append(numero ? new BigDecimal(v.toString()).toPlainString() : celdaCsv(seguro(texto(v, f))));
            }
            sb.append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String celdaCsv(String s) {
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    // ------------------------------------------------------------------ Excel

    private byte[] xlsx(ReporteTabla r) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Reporte");
            XSSFFont negrita = wb.createFont();
            negrita.setBold(true);
            XSSFFont tituloFont = wb.createFont();
            tituloFont.setBold(true);
            tituloFont.setFontHeightInPoints((short) 14);
            CellStyle titulo = wb.createCellStyle();
            titulo.setFont(tituloFont);
            CellStyle encabezado = wb.createCellStyle();
            encabezado.setFont(negrita);
            CellStyle dinero = wb.createCellStyle();
            dinero.setDataFormat(wb.createDataFormat().getFormat("\"$\"#,##0.00"));
            CellStyle dineroNegrita = wb.createCellStyle();
            dineroNegrita.cloneStyleFrom(dinero);
            dineroNegrita.setFont(negrita);
            CellStyle entero = wb.createCellStyle();
            entero.setDataFormat(wb.createDataFormat().getFormat("#,##0"));
            CellStyle decimal = wb.createCellStyle();
            decimal.setDataFormat(wb.createDataFormat().getFormat("#,##0.0"));
            CellStyle porcentaje = wb.createCellStyle();
            porcentaje.setDataFormat(wb.createDataFormat().getFormat("0.0\"%\""));

            int fila = 0;
            celda(sh.createRow(fila++), 0, r.titulo(), titulo);
            celda(sh.createRow(fila++), 0, subtitulo(r), null);
            celda(sh.createRow(fila++), 0, r.base(), null);
            fila++;

            List<Columna> cols = r.columnas();
            Row head = sh.createRow(fila++);
            for (int i = 0; i < cols.size(); i++) celda(head, i, cols.get(i).label(), encabezado);
            int primeraFilaDatos = fila;

            for (Map<String, Object> datos : r.filas()) {
                Row row = sh.createRow(fila++);
                for (int i = 0; i < cols.size(); i++) {
                    Columna c = cols.get(i);
                    Object v = datos.get(c.key());
                    String f = formatoDe(c, datos);
                    if (v instanceof Number n && !"text".equals(f) && !"enum".equals(f)) {
                        Cell cell = row.createCell(i);
                        cell.setCellValue(n.doubleValue());
                        cell.setCellStyle(switch (f) {
                            case "money" -> dinero;
                            case "percent" -> porcentaje;
                            case "number" -> decimal;
                            default -> entero;
                        });
                    } else {
                        celda(row, i, seguro(texto(v, f)), null);
                    }
                }
            }

            if (!r.totales().isEmpty()) {
                Row tot = sh.createRow(fila++);
                celda(tot, 0, "Total", encabezado);
                for (Total t : r.totales()) {
                    int i = indice(cols, t.key());
                    if (i <= 0) continue;
                    Cell cell = tot.createCell(i);
                    cell.setCellValue(new BigDecimal(t.value().toString()).doubleValue());
                    cell.setCellStyle("money".equals(t.formato()) ? dineroNegrita : entero);
                }
            }
            fila++;
            for (String n : r.notas()) celda(sh.createRow(fila++), 0, n, null);

            for (int i = 0; i < cols.size(); i++) {
                sh.autoSizeColumn(i);
                sh.setColumnWidth(i, Math.min(sh.getColumnWidth(i) + 512, 60 * 256));
            }
            if (primeraFilaDatos > 0) sh.createFreezePane(0, primeraFilaDatos);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static int indice(List<Columna> cols, String key) {
        for (int i = 0; i < cols.size(); i++) if (cols.get(i).key().equals(key)) return i;
        return -1;
    }

    private static void celda(Row row, int col, String valor, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(valor == null ? "" : valor);
        if (estilo != null) cell.setCellStyle(estilo);
    }

    // ------------------------------------------------------------------ PDF

    private byte[] pdf(ReporteTabla r) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Columna> cols = r.columnas();
        Document doc = new Document(cols.size() > 6 ? PageSize.LETTER.rotate() : PageSize.LETTER, 28, 28, 28, 28);
        PdfWriter.getInstance(doc, out);
        doc.open();
        Color gris = new Color(100, 116, 139);
        Font fTitulo = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15);
        Font fSub = FontFactory.getFont(FontFactory.HELVETICA, 9, gris);
        Font fHead = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8);
        Font fBody = FontFactory.getFont(FontFactory.HELVETICA, 8);
        Font fBold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8);

        doc.add(new Paragraph(r.titulo(), fTitulo));
        doc.add(new Paragraph(subtitulo(r), fSub));
        Paragraph base = new Paragraph(r.base(), fSub);
        base.setSpacingAfter(10);
        doc.add(base);

        PdfPTable tabla = new PdfPTable(cols.size());
        tabla.setWidthPercentage(100);
        tabla.setHeaderRows(1);
        for (Columna c : cols) {
            PdfPCell cell = new PdfPCell(new Phrase(c.label(), fHead));
            cell.setBackgroundColor(new Color(241, 245, 249));
            cell.setPadding(4);
            cell.setHorizontalAlignment(numerica(c.formato()) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            tabla.addCell(cell);
        }
        for (Map<String, Object> fila : r.filas()) {
            for (Columna c : cols) {
                String f = formatoDe(c, fila);
                PdfPCell cell = new PdfPCell(new Phrase(texto(fila.get(c.key()), f), fBody));
                cell.setPadding(3);
                cell.setBorderColor(new Color(226, 232, 240));
                cell.setHorizontalAlignment(numerica(f) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                tabla.addCell(cell);
            }
        }
        if (!r.totales().isEmpty()) {
            for (int i = 0; i < cols.size(); i++) {
                Columna c = cols.get(i);
                Total t = r.totales().stream().filter(x -> x.key().equals(c.key())).findFirst().orElse(null);
                String txt = t != null ? texto(t.value(), t.formato()) : (i == 0 ? "Total" : "");
                PdfPCell cell = new PdfPCell(new Phrase(txt, fBold));
                cell.setPadding(4);
                cell.setHorizontalAlignment(numerica(c.formato()) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                tabla.addCell(cell);
            }
        }
        doc.add(tabla);
        if (r.filas().isEmpty()) doc.add(new Paragraph("Sin datos en el periodo.", fSub));
        for (String n : r.notas()) doc.add(new Paragraph(n, fSub));
        doc.close();
        return out.toByteArray();
    }

    private static boolean numerica(String formato) {
        return switch (formato) {
            case "money", "count", "number", "percent", "auto" -> true;
            default -> false;
        };
    }
}
