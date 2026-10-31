package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.VentaRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Excel (.xlsx) del reporte de fin de dia de una caja (homologado con DemoPV#CashCutReportExcelService),
 * con tres hojas:
 *  - Resumen: una fila por corte (fondo, ventas, membresias, entradas y salidas, esperado y
 *    arqueo) mas totales y utilidad del periodo.
 *  - Ventas: totales por metodo de pago y el detalle de cada venta completada.
 *  - Productos: cada linea vendida con categoria, piezas, descuento y subtotal.
 * Debe llamarse dentro de una transaccion (lee ventas y sus lineas, LAZY).
 */
@Service
public class ReporteCajaExcelService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final VentaRepository ventaRepository;

    public ReporteCajaExcelService(VentaRepository ventaRepository) {
        this.ventaRepository = ventaRepository;
    }

    public byte[] generar(String centroNombre, List<CorteCaja> cortes) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Estilos e = new Estilos(wb);
            resumen(wb.createSheet("Resumen"), e, centroNombre, cortes);

            Map<CorteCaja, List<Venta>> ventasPorCorte = new LinkedHashMap<>();
            for (CorteCaja c : cortes) {
                ventasPorCorte.put(c, ventaRepository.findByCorteCajaId(c.getId()).stream()
                        .filter(v -> v.getEstado() == EstadoVenta.COMPLETADA).toList());
            }
            ventas(wb.createSheet("Ventas"), e, ventasPorCorte);
            productos(wb.createSheet("Productos"), e, ventasPorCorte);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte de fin de dia en Excel", ex);
        }
    }

    // ENTRADAS/RETIROS/REEMBOLSOS/PRESTAMOS mueven la caja pero no son ingresos ni gastos: solo
    // GASTOS baja la utilidad. CONTADO/DIFERENCIA es el arqueo (vacio si nadie conto).
    private void resumen(Sheet sheet, Estilos e, String centroNombre, List<CorteCaja> cortes) {
        int r = 0;
        Row titulo = sheet.createRow(r++);
        celda(titulo, 0, "CENTRO", e.negrita);
        titulo.createCell(1).setCellValue(centroNombre);
        r++;
        encabezado(sheet, r++, e, "CAJA", "CAJERO", "APERTURA", "CIERRE", "FONDO INICIAL", "TOTAL VENTAS", "VENTAS EFECTIVO",
                "MEMBRESÍAS", "MEMBRESÍAS EFECTIVO", "ENTRADAS", "GASTOS", "RETIROS", "REEMBOLSOS", "PRÉSTAMOS A OTRAS CAJAS",
                "EFECTIVO ESPERADO", "CONTADO", "DIFERENCIA");

        BigDecimal ventas = BigDecimal.ZERO, membresias = BigDecimal.ZERO, gastos = BigDecimal.ZERO, retiros = BigDecimal.ZERO;
        for (CorteCaja c : cortes) {
            BigDecimal memTotal = nz(c.getMembresiasEfectivo()).add(nz(c.getMembresiasTarjeta()))
                    .add(nz(c.getMembresiasTransferencia())).add(nz(c.getMembresiasOtro()));
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(c.getCajaRegistradora() != null ? c.getCajaRegistradora().getNombre() : "—");
            row.createCell(1).setCellValue(c.getUsuario().getNombre());
            row.createCell(2).setCellValue(c.getAbiertoEn() != null ? c.getAbiertoEn().format(FMT) : "—");
            row.createCell(3).setCellValue(c.getCerradoEn() != null ? c.getCerradoEn().format(FMT) : "—");
            dinero(row, 4, e, c.getMontoInicial());
            dinero(row, 5, e, c.getTotalVentas());
            dinero(row, 6, e, c.getVentasEfectivo());
            dinero(row, 7, e, memTotal);
            dinero(row, 8, e, c.getMembresiasEfectivo());
            dinero(row, 9, e, c.getTotalEntradas());
            dinero(row, 10, e, c.getGastos());
            dinero(row, 11, e, c.getTotalRetiros());
            dinero(row, 12, e, c.getTotalReembolsos());
            dinero(row, 13, e, c.getTotalPrestamosSalida());
            dinero(row, 14, e, c.getMontoFinal());
            if (c.getMontoContado() != null) {
                dinero(row, 15, e, c.getMontoContado());
                dinero(row, 16, e, c.getDiferenciaEfectivo());
            } else {
                row.createCell(15).setCellValue("No contado");
            }
            ventas = ventas.add(nz(c.getTotalVentas()));
            membresias = membresias.add(memTotal);
            gastos = gastos.add(nz(c.getGastos()));
            retiros = retiros.add(nz(c.getTotalRetiros()));
        }
        Row total = sheet.createRow(r++);
        celda(total, 0, "TOTAL", e.negrita);
        dinero(total, 5, e, ventas);
        dinero(total, 7, e, membresias);
        dinero(total, 10, e, gastos);
        dinero(total, 11, e, retiros);
        r++;
        Row utilidad = sheet.createRow(r);
        celda(utilidad, 0, "UTILIDAD (ventas + membresías − gastos)", e.negrita);
        dinero(utilidad, 1, e, ventas.add(membresias).subtract(gastos));
        autoajustar(sheet, 17);
    }

    private void ventas(Sheet sheet, Estilos e, Map<CorteCaja, List<Venta>> ventasPorCorte) {
        int r = 0;
        Map<MetodoPago, Integer> cuantas = new EnumMap<>(MetodoPago.class);
        Map<MetodoPago, BigDecimal> totales = new EnumMap<>(MetodoPago.class);
        BigDecimal granTotal = BigDecimal.ZERO;
        for (List<Venta> lista : ventasPorCorte.values()) {
            for (Venta v : lista) {
                cuantas.merge(v.getMetodoPago(), 1, Integer::sum);
                totales.merge(v.getMetodoPago(), v.getTotal(), BigDecimal::add);
                granTotal = granTotal.add(v.getTotal());
            }
        }
        encabezado(sheet, r++, e, "MÉTODO", "VENTAS", "TOTAL");
        for (MetodoPago mp : MetodoPago.values()) {
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(metodo(mp));
            row.createCell(1).setCellValue(cuantas.getOrDefault(mp, 0));
            dinero(row, 2, e, totales.getOrDefault(mp, BigDecimal.ZERO));
        }
        Row total = sheet.createRow(r++);
        celda(total, 0, "TOTAL", e.negrita);
        dinero(total, 2, e, granTotal);
        r += 2;

        encabezado(sheet, r++, e, "FOLIO", "FECHA", "CLIENTE", "MÉTODO", "VENDEDOR", "DESCUENTO", "TOTAL");
        for (Map.Entry<CorteCaja, List<Venta>> entry : ventasPorCorte.entrySet()) {
            for (Venta v : entry.getValue()) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(v.getId());
                row.createCell(1).setCellValue(v.getCreatedAt() != null ? v.getCreatedAt().format(FMT) : "—");
                row.createCell(2).setCellValue(v.getClienteNombre() != null && !v.getClienteNombre().isBlank() ? v.getClienteNombre() : "—");
                row.createCell(3).setCellValue(metodo(v.getMetodoPago()));
                row.createCell(4).setCellValue(entry.getKey().getUsuario().getNombre());
                dinero(row, 5, e, v.getDescuento());
                dinero(row, 6, e, v.getTotal());
            }
        }
        autoajustar(sheet, 7);
    }

    private void productos(Sheet sheet, Estilos e, Map<CorteCaja, List<Venta>> ventasPorCorte) {
        int r = 0;
        encabezado(sheet, r++, e, "FOLIO", "FECHA", "ARTÍCULO", "CATEGORÍA", "PIEZAS", "VENDEDOR", "DESCUENTO", "SUBTOTAL");
        BigDecimal total = BigDecimal.ZERO, descuento = BigDecimal.ZERO;
        for (Map.Entry<CorteCaja, List<Venta>> entry : ventasPorCorte.entrySet()) {
            for (Venta v : entry.getValue()) {
                for (VentaItem item : v.getItems()) {
                    Row row = sheet.createRow(r++);
                    row.createCell(0).setCellValue(v.getId());
                    row.createCell(1).setCellValue(v.getCreatedAt() != null ? v.getCreatedAt().format(FMT) : "—");
                    row.createCell(2).setCellValue(item.getArticuloNombre());
                    String categorias = item.getArticulo() == null ? "—" : item.getArticulo().getCategorias().stream()
                            .map(CategoriaInventario::getNombre).sorted().collect(Collectors.joining(", "));
                    row.createCell(3).setCellValue(categorias.isBlank() ? "—" : categorias);
                    row.createCell(4).setCellValue(item.getCantidad());
                    row.createCell(5).setCellValue(entry.getKey().getUsuario().getNombre());
                    dinero(row, 6, e, item.getDescuento());
                    dinero(row, 7, e, item.getSubtotal());
                    total = total.add(nz(item.getSubtotal()));
                    descuento = descuento.add(nz(item.getDescuento()));
                }
            }
        }
        Row fila = sheet.createRow(r);
        celda(fila, 0, "TOTAL", e.negrita);
        dinero(fila, 6, e, descuento);
        dinero(fila, 7, e, total);
        autoajustar(sheet, 8);
    }

    private static String metodo(MetodoPago mp) {
        return switch (mp) {
            case EFECTIVO -> "EFECTIVO";
            case TARJETA -> "TARJETA";
            case TRANSFERENCIA -> "TRANSFERENCIA";
            case OTRO -> "OTRO";
        };
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private static void encabezado(Sheet sheet, int r, Estilos e, String... titulos) {
        Row row = sheet.createRow(r);
        for (int i = 0; i < titulos.length; i++) celda(row, i, titulos[i], e.encabezado);
    }

    private static void celda(Row row, int col, String valor, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(valor);
        cell.setCellStyle(estilo);
    }

    private static void dinero(Row row, int col, Estilos e, BigDecimal valor) {
        Cell cell = row.createCell(col);
        cell.setCellValue(nz(valor).doubleValue());
        cell.setCellStyle(e.dinero);
    }

    private static void autoajustar(Sheet sheet, int columnas) {
        for (int i = 0; i < columnas; i++) sheet.autoSizeColumn(i);
    }

    private static final class Estilos {
        final CellStyle encabezado;
        final CellStyle negrita;
        final CellStyle dinero;

        Estilos(Workbook wb) {
            Font blanca = wb.createFont();
            blanca.setBold(true);
            blanca.setColor(IndexedColors.WHITE.getIndex());
            encabezado = wb.createCellStyle();
            encabezado.setFont(blanca);
            encabezado.setFillForegroundColor(IndexedColors.GREY_50_PERCENT.getIndex());
            encabezado.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Font bold = wb.createFont();
            bold.setBold(true);
            negrita = wb.createCellStyle();
            negrita.setFont(bold);

            dinero = wb.createCellStyle();
            dinero.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
        }
    }
}
