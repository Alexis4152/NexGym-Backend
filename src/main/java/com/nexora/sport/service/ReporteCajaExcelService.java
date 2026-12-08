package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.ApartadoPlanRepository;
import com.nexora.sport.repository.MovimientoEfectivoRepository;
import com.nexora.sport.repository.PagoMembresiaRepository;
import com.nexora.sport.repository.VentaRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Excel (.xlsx) del reporte de fin de dia de una caja (homologado con DemoPV#CashCutReportExcelService),
 * con cuatro hojas:
 *  - Cómo se calcula: que significa cada dato del Resumen.
 *  - Resumen: los conceptos hacia abajo por bloques (ventas, membresias, devoluciones, utilidad,
 *    efectivo en caja y lo registrado antes de abrir), una columna por turno y TOTAL DEL DIA.
 *  - Ventas: totales por metodo de pago y el detalle de cada venta completada.
 *  - Productos: cada linea vendida con categoria, piezas, descuento y subtotal.
 * Debe llamarse dentro de una transaccion (lee ventas y sus lineas, LAZY).
 */
@Service
public class ReporteCajaExcelService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final VentaRepository ventaRepository;
    private final MovimientoEfectivoRepository movimientoRepository;
    private final PagoMembresiaRepository pagoMembresiaRepository;
    private final ApartadoPlanRepository apartadoPlanRepository;

    public ReporteCajaExcelService(VentaRepository ventaRepository, MovimientoEfectivoRepository movimientoRepository,
                                   PagoMembresiaRepository pagoMembresiaRepository, ApartadoPlanRepository apartadoPlanRepository) {
        this.ventaRepository = ventaRepository;
        this.movimientoRepository = movimientoRepository;
        this.pagoMembresiaRepository = pagoMembresiaRepository;
        this.apartadoPlanRepository = apartadoPlanRepository;
    }

    public byte[] generar(String centroNombre, List<CorteCaja> cortes) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Estilos e = new Estilos(wb);
            comoSeCalcula(wb.createSheet("Cómo se calcula"), e);
            resumen(wb.createSheet("Resumen"), e, centroNombre, cortes);
            wb.setActiveSheet(1);

            Map<CorteCaja, List<Venta>> ventasPorCorte = new LinkedHashMap<>();
            for (CorteCaja c : cortes) {
                ventasPorCorte.put(c, ventaRepository.findByCorteCajaId(c.getId()).stream()
                        .filter(v -> v.getEstado() == EstadoVenta.COMPLETADA).toList());
            }
            ventas(wb.createSheet("Ventas"), e, ventasPorCorte);
            productos(wb.createSheet("Productos"), e, ventasPorCorte);

            // Informativo (no entra al corte): anticipos de apartado de plan pagados por transferencia
            // en el dia del reporte, validados o no. Van en su propia hoja para no mezclarlos con el efectivo.
            List<ApartadoPlan> anticipos = anticiposTransferencia(cortes);
            if (!anticipos.isEmpty()) anticiposSheet(wb.createSheet("Anticipos (transf.)"), e, anticipos);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte de fin de dia en Excel", ex);
        }
    }

    /** Hoja "Cómo se calcula": que significa cada dato de la hoja Resumen (DemoPV#buildComoSeCalcula). */
    private void comoSeCalcula(Sheet sheet, Estilos e) {
        int r = 0;
        encabezado(sheet, r++, e, "BLOQUE", "DATO", "CÓMO SE CALCULA");
        String[][] filas = {
                {"Columnas", "Turnos", "Cada turno del reporte es una columna, con su cajero y su horario."},
                {"Columnas", "TOTAL DEL DÍA", "Suma de los turnos, excepto en Efectivo en caja: Fondo inicial es el del primer turno de cada caja; Efectivo esperado y Contado son los del último, porque lo que deja un turno es el fondo del siguiente."},
                {"Ventas de tienda", "Efectivo / Tarjeta / Transferencia / Otro", "Lo cobrado en la tienda en el turno con cada método. No cuenta las ventas canceladas."},
                {"Ventas de tienda", "Crédito (fiado)", "Ventas a crédito a alumnos: son venta, pero no entra dinero en ese momento."},
                {"Ventas de tienda", "Total ventas", "Suma de los métodos, incluido el crédito."},
                {"Abonos de crédito", "Efectivo / Tarjeta / Transferencia", "Pagos a cuenta de créditos cobrados en el turno (al vender a crédito o desde Créditos). Los de efectivo entran a la caja."},
                {"Membresías", "Efectivo / Tarjeta / Transferencia / Otro", "Pagos de membresía cobrados en el turno con cada método. No cuenta los pagos cancelados."},
                {"Membresías", "Total membresías", "Suma de los métodos."},
                {"Devoluciones", "Efectivo", "Efectivo devuelto en el turno al cancelar ventas o pagos de turnos ya cerrados. Sale de la caja."},
                {"Devoluciones", "Tarjeta / Transferencia", "Ventas o pagos con tarjeta o transferencia de turnos ya cerrados que se cancelaron en el turno. No sale de la caja, así que no cambia el Efectivo esperado."},
                {"Devoluciones", "Total devoluciones", "Suma de los métodos."},
                {"Cancelaciones", "Ventas canceladas (núm.) / Monto cancelado", "Ventas del turno que se cancelaron, con su número y su importe. No cuentan como ventas ni mueven el efectivo; se registran aparte."},
                {"Utilidad", "Gastos", "Efectivo que se pagó de la caja en gastos, incluidos los registrados antes de abrir el turno."},
                {"Utilidad", "Utilidad total", "Total ventas + Total membresías − Total devoluciones − Gastos."},
                {"Utilidad", "Utilidad en efectivo", "Ventas en efectivo + Membresías en efectivo + Abonos de crédito en efectivo − Devoluciones en efectivo − Gastos. No incluye tarjeta, transferencia, otro ni crédito."},
                {"Efectivo en caja", "Fondo inicial", "Efectivo con el que abrió el turno (lo que contó al recibir la caja)."},
                {"Efectivo en caja", "+ Ventas en efectivo", "Lo cobrado en efectivo en la tienda en el turno."},
                {"Efectivo en caja", "+ Membresías en efectivo", "Pagos de membresía cobrados en efectivo en el turno."},
                {"Efectivo en caja", "+ Abonos de crédito en efectivo", "Pagos a cuenta de créditos cobrados en efectivo en el turno."},
                {"Efectivo en caja", "+ Entradas", "Efectivo que entró sin ser cobro: aportes, entradas de cambio, pagos de faltantes y préstamos recibidos de otras cajas."},
                {"Efectivo en caja", "− Gastos", "Gastos pagados durante el turno. Los registrados antes de abrir ya no están en el Fondo inicial."},
                {"Efectivo en caja", "− Retiros", "Efectivo que se sacó de la caja (al dueño, al banco, a la caja fuerte u otro destino)."},
                {"Efectivo en caja", "− Reembolsos", "Efectivo pagado de la caja para reembolsar un aporte."},
                {"Efectivo en caja", "− Préstamos a otras cajas", "Efectivo prestado a otra caja."},
                {"Efectivo en caja", "− Devoluciones en efectivo", "Efectivo devuelto en el turno al cancelar cobros de turnos ya cerrados."},
                {"Efectivo en caja", "Efectivo esperado", "Fondo inicial + Ventas en efectivo + Membresías en efectivo + Abonos de crédito en efectivo + Entradas − Gastos − Retiros − Reembolsos − Préstamos a otras cajas − Devoluciones en efectivo."},
                {"Efectivo en caja", "Contado", "Efectivo que se contó al cerrar el turno."},
                {"Efectivo en caja", "Diferencia", "Contado − Efectivo esperado. Negativo = faltó dinero; positivo = sobró."},
                {"Antes de abrir el turno", "Movimientos", "Gastos, retiros y entradas registrados con la caja cerrada. Ya están descontados del Fondo inicial, así que no cambian el Efectivo esperado."},
        };
        for (String[] fila : filas) {
            Row row = sheet.createRow(r++);
            for (int c = 0; c < fila.length; c++) celda(row, c, fila[c], e.ajustado);
        }
        sheet.setColumnWidth(0, 22 * 256);
        sheet.setColumnWidth(1, 38 * 256);
        sheet.setColumnWidth(2, 95 * 256);
    }

    /**
     * Hoja "Resumen" (DemoPV#buildResumen): los conceptos hacia abajo en bloques (Ventas de
     * tienda, Membresias, Devoluciones, Utilidad, Efectivo en caja y lo de antes de abrir), una
     * columna por turno y al final TOTAL DEL DIA. ENTRADAS/RETIROS/REEMBOLSOS/PRESTAMOS mueven la
     * caja pero no son ingresos ni gastos: solo GASTOS y DEVOLUCIONES bajan la utilidad.
     */
    private void resumen(Sheet sheet, Estilos e, String centroNombre, List<CorteCaja> cortes) {
        Map<Long, List<MovimientoEfectivo>> antesDeAbrir = new HashMap<>();
        Map<Long, Map<MetodoPago, BigDecimal>> devNoEfectivo = new HashMap<>();
        for (CorteCaja c : cortes) {
            antesDeAbrir.put(c.getId(), movimientoRepository.findByRecibidoPorCorteIdOrderByCreatedAtAsc(c.getId()));
            devNoEfectivo.put(c.getId(), devolucionesNoEfectivo(c));
        }
        Function<CorteCaja, BigDecimal> devTarjeta = c -> devNoEfectivo.get(c.getId()).getOrDefault(MetodoPago.TARJETA, BigDecimal.ZERO);
        Function<CorteCaja, BigDecimal> devTransferencia = c -> devNoEfectivo.get(c.getId()).getOrDefault(MetodoPago.TRANSFERENCIA, BigDecimal.ZERO);
        Function<CorteCaja, BigDecimal> devOtro = c -> devNoEfectivo.get(c.getId()).getOrDefault(MetodoPago.OTRO, BigDecimal.ZERO);
        Function<CorteCaja, BigDecimal> devoluciones = c -> nz(c.getTotalDevoluciones()).add(devTarjeta.apply(c))
                .add(devTransferencia.apply(c)).add(devOtro.apply(c));
        Function<CorteCaja, BigDecimal> membresias = c -> nz(c.getMembresiasEfectivo()).add(nz(c.getMembresiasTarjeta()))
                .add(nz(c.getMembresiasTransferencia())).add(nz(c.getMembresiasOtro()));
        // Un gasto antes de abrir si baja la utilidad, aunque ya no pase por el efectivo del turno.
        Function<CorteCaja, BigDecimal> gastos = c -> antesDeAbrir.get(c.getId()).stream()
                .filter(m -> m.getTipo() == TipoMovimientoEfectivo.GASTO).map(MovimientoEfectivo::getMonto)
                .reduce(nz(c.getGastos()), BigDecimal::add);
        boolean hayCredito = cortes.stream().anyMatch(c -> nz(c.getVentasCredito()).signum() != 0
                || nz(c.getAbonosCreditoEfectivo()).signum() != 0 || nz(c.getAbonosCreditoTarjeta()).signum() != 0
                || nz(c.getAbonosCreditoTransferencia()).signum() != 0);
        boolean hayOtro = cortes.stream().anyMatch(c -> nz(c.getVentasOtro()).signum() != 0 || nz(c.getMembresiasOtro()).signum() != 0
                || devOtro.apply(c).signum() != 0);

        int r = 0;
        Row titulo = sheet.createRow(r++);
        celda(titulo, 0, "CORTE DE CAJA", e.titulo);
        List<String> cajas = cortes.stream().map(ReporteCajaExcelService::nombreCaja).distinct().toList();
        fila(sheet, r++, e, "Centro", centroNombre);
        fila(sheet, r++, e, "Caja", String.join(", ", cajas));
        fila(sheet, r++, e, "Día", diaDelReporte(cortes));
        r++;

        Row head = sheet.createRow(r++);
        head.setHeightInPoints(48);
        celda(head, 0, "CONCEPTO", e.encabezado);
        for (int i = 0; i < cortes.size(); i++) {
            CorteCaja c = cortes.get(i);
            String caja = cajas.size() > 1 ? nombreCaja(c) + " · " : "";
            celda(head, i + 1, caja + "TURNO " + (i + 1) + "\n" + c.getUsuario().getNombre() + "\n" + horario(c), e.encabezadoDerecha);
        }
        int totalCol = cortes.size() + 1;
        celda(head, totalCol, "TOTAL DEL DÍA", e.encabezadoDerecha);
        sheet.createFreezePane(1, r);

        r = seccion(sheet, r, e, "VENTAS DE TIENDA", totalCol);
        r = linea(sheet, r, e, false, "Efectivo", cortes, CorteCaja::getVentasEfectivo);
        r = linea(sheet, r, e, false, "Tarjeta", cortes, CorteCaja::getVentasTarjeta);
        r = linea(sheet, r, e, false, "Transferencia", cortes, CorteCaja::getVentasTransferencia);
        if (hayOtro) r = linea(sheet, r, e, false, "Otro", cortes, CorteCaja::getVentasOtro);
        if (hayCredito) r = linea(sheet, r, e, false, "Crédito (fiado)", cortes, CorteCaja::getVentasCredito);
        r = linea(sheet, r, e, true, "Total ventas", cortes, CorteCaja::getTotalVentas) + 1;

        if (hayCredito) {
            r = seccion(sheet, r, e, "ABONOS DE CRÉDITO", totalCol);
            r = linea(sheet, r, e, false, "Efectivo", cortes, CorteCaja::getAbonosCreditoEfectivo);
            r = linea(sheet, r, e, false, "Tarjeta", cortes, CorteCaja::getAbonosCreditoTarjeta);
            r = linea(sheet, r, e, false, "Transferencia", cortes, CorteCaja::getAbonosCreditoTransferencia);
            r = linea(sheet, r, e, true, "Total abonos", cortes, c -> nz(c.getAbonosCreditoEfectivo())
                    .add(nz(c.getAbonosCreditoTarjeta())).add(nz(c.getAbonosCreditoTransferencia()))) + 1;
        }

        r = seccion(sheet, r, e, "MEMBRESÍAS", totalCol);
        r = linea(sheet, r, e, false, "Efectivo", cortes, CorteCaja::getMembresiasEfectivo);
        r = linea(sheet, r, e, false, "Tarjeta", cortes, CorteCaja::getMembresiasTarjeta);
        r = linea(sheet, r, e, false, "Transferencia", cortes, CorteCaja::getMembresiasTransferencia);
        if (hayOtro) r = linea(sheet, r, e, false, "Otro", cortes, CorteCaja::getMembresiasOtro);
        r = linea(sheet, r, e, true, "Total membresías", cortes, membresias) + 1;

        r = seccion(sheet, r, e, "DEVOLUCIONES", totalCol);
        r = linea(sheet, r, e, false, "Efectivo", cortes, CorteCaja::getTotalDevoluciones);
        r = linea(sheet, r, e, false, "Tarjeta", cortes, devTarjeta);
        r = linea(sheet, r, e, false, "Transferencia", cortes, devTransferencia);
        if (hayOtro) r = linea(sheet, r, e, false, "Otro", cortes, devOtro);
        r = linea(sheet, r, e, true, "Total devoluciones", cortes, devoluciones) + 1;

        // Cancelaciones del turno: no cuentan como ventas ni mueven el efectivo, pero se registran
        // aparte para que el reporte del dia las deje a la vista.
        if (cortes.stream().anyMatch(c -> c.getCanceladas() > 0)) {
            r = seccion(sheet, r, e, "CANCELACIONES", totalCol);
            Row cuenta = sheet.createRow(r++);
            celda(cuenta, 0, "Ventas canceladas (núm.)", e.texto);
            int totalCanceladas = 0;
            for (int i = 0; i < cortes.size(); i++) {
                int n = cortes.get(i).getCanceladas();
                totalCanceladas += n;
                Cell cell = cuenta.createCell(i + 1);
                cell.setCellValue(n);
                cell.setCellStyle(e.texto);
            }
            Cell totalCanceladasCell = cuenta.createCell(totalCol);
            totalCanceladasCell.setCellValue(totalCanceladas);
            totalCanceladasCell.setCellStyle(e.negrita);
            r = linea(sheet, r, e, true, "Monto cancelado", cortes, CorteCaja::getTotalCancelado) + 1;
        }

        r = seccion(sheet, r, e, "UTILIDAD", totalCol);
        r = linea(sheet, r, e, false, "Gastos", cortes, gastos);
        r = linea(sheet, r, e, true, "Utilidad total", cortes,
                c -> nz(c.getTotalVentas()).add(membresias.apply(c)).subtract(devoluciones.apply(c)).subtract(gastos.apply(c)));
        r = linea(sheet, r, e, true, "Utilidad en efectivo", cortes,
                c -> nz(c.getVentasEfectivo()).add(nz(c.getMembresiasEfectivo())).add(nz(c.getAbonosCreditoEfectivo()))
                        .subtract(nz(c.getTotalDevoluciones()))
                        .subtract(gastos.apply(c))) + 1;

        // Lo que deja un turno es el fondo del siguiente: en el total cuenta el primero y el
        // ultimo de cada caja (los cortes sin caja no se encadenan: cada uno va por su lado).
        Map<Object, CorteCaja> primeroDeCaja = new LinkedHashMap<>();
        Map<Object, CorteCaja> ultimoDeCaja = new LinkedHashMap<>();
        for (CorteCaja c : cortes) {
            Object llave = c.getCajaRegistradora() != null ? c.getCajaRegistradora().getId() : "corte-" + c.getId();
            primeroDeCaja.putIfAbsent(llave, c);
            ultimoDeCaja.put(llave, c);
        }

        r = seccion(sheet, r, e, "EFECTIVO EN CAJA", totalCol);
        r = linea(sheet, r, e, false, "Fondo inicial", cortes, CorteCaja::getMontoInicial, suma(primeroDeCaja.values(), CorteCaja::getMontoInicial));
        r = linea(sheet, r, e, false, "+ Ventas en efectivo", cortes, CorteCaja::getVentasEfectivo);
        r = linea(sheet, r, e, false, "+ Membresías en efectivo", cortes, CorteCaja::getMembresiasEfectivo);
        if (hayCredito) r = linea(sheet, r, e, false, "+ Abonos de crédito en efectivo", cortes, CorteCaja::getAbonosCreditoEfectivo);
        r = linea(sheet, r, e, false, "+ Entradas", cortes, CorteCaja::getTotalEntradas);
        r = linea(sheet, r, e, false, "− Gastos", cortes, c -> nz(c.getGastos()).negate());
        r = linea(sheet, r, e, false, "− Retiros", cortes, c -> nz(c.getTotalRetiros()).negate());
        r = linea(sheet, r, e, false, "− Reembolsos", cortes, c -> nz(c.getTotalReembolsos()).negate());
        r = linea(sheet, r, e, false, "− Préstamos a otras cajas", cortes, c -> nz(c.getTotalPrestamosSalida()).negate());
        r = linea(sheet, r, e, false, "− Devoluciones en efectivo", cortes, c -> nz(c.getTotalDevoluciones()).negate());
        r = linea(sheet, r, e, true, "Efectivo esperado", cortes, CorteCaja::getMontoFinal, suma(ultimoDeCaja.values(), CorteCaja::getMontoFinal));

        Row contado = sheet.createRow(r++);
        celda(contado, 0, "Contado", e.texto);
        for (int i = 0; i < cortes.size(); i++) celdaContado(contado, i + 1, e, e.dinero, cortes.get(i).getMontoContado());
        boolean todosContados = ultimoDeCaja.values().stream().allMatch(c -> c.getMontoContado() != null);
        celdaContado(contado, totalCol, e, e.dineroNegrita, todosContados ? suma(ultimoDeCaja.values(), CorteCaja::getMontoContado) : null);
        r = linea(sheet, r, e, true, "Diferencia", cortes, CorteCaja::getDiferenciaEfectivo) + 1;

        if (antesDeAbrir.values().stream().anyMatch(l -> !l.isEmpty())) {
            r = seccion(sheet, r, e, "ANTES DE ABRIR EL TURNO", totalCol);
            for (CorteCaja c : cortes) {
                for (MovimientoEfectivo m : antesDeAbrir.get(c.getId())) {
                    BigDecimal conSigno = m.getTipo().isSalida() ? m.getMonto().negate() : m.getMonto();
                    r = linea(sheet, r, e, false, etiquetaAntesDeAbrir(m), cortes, x -> x == c ? conSigno : BigDecimal.ZERO);
                    sheet.getRow(r - 1).getCell(0).setCellStyle(e.ajustado);
                }
            }
        }

        sheet.setColumnWidth(0, 36 * 256);
        for (int c = 1; c <= totalCol; c++) sheet.setColumnWidth(c, 30 * 256);
        sheet.setDisplayGridlines(false);
        sheet.setFitToPage(true);
        sheet.getPrintSetup().setFitWidth((short) 1);
        sheet.getPrintSetup().setFitHeight((short) 1);
    }

    /** Ventas y pagos con tarjeta/transferencia/otro de turnos ya cerrados que el cajero cancelo en este turno. */
    private Map<MetodoPago, BigDecimal> devolucionesNoEfectivo(CorteCaja c) {
        Map<MetodoPago, BigDecimal> porMetodo = new EnumMap<>(MetodoPago.class);
        LocalDateTime hasta = c.getCerradoEn() != null ? c.getCerradoEn() : LocalDateTime.now();
        Long cajero = c.getUsuario().getId();
        for (Venta v : ventaRepository.canceladasNoEfectivoEnTurno(cajero, c.getId(), c.getAbiertoEn(), hasta)) {
            if (CorteCaja.cerradoAntesDe(v.getCorteCaja(), v.getCanceladaEn())) porMetodo.merge(v.getMetodoPago(), v.getTotal(), BigDecimal::add);
        }
        for (PagoMembresia p : pagoMembresiaRepository.canceladosNoEfectivoEnTurno(cajero, c.getId(), c.getAbiertoEn(), hasta)) {
            if (CorteCaja.cerradoAntesDe(p.getCorteCaja(), p.getCanceladoEn())) porMetodo.merge(p.getMetodoPago(), p.getMonto(), BigDecimal::add);
        }
        return porMetodo;
    }

    /** Que fue el movimiento, a donde fue, quien y a que hora. */
    private static String etiquetaAntesDeAbrir(MovimientoEfectivo m) {
        String que = switch (m.getTipo()) {
            case RETIRO -> "Retiro · " + (m.getDestino() != null ? m.getDestino().describir(m.getDestinoOtro()) : "—");
            case GASTO -> "Gasto · " + m.getConcepto();
            default -> "Entrada" + (m.getConcepto() != null ? " · " + m.getConcepto() : "");
        };
        String persona = m.getPersona() != null ? m.getPersona().getNombre() : m.getRegistradoPor().getNombre();
        LocalDateTime cuando = m.getOcurridoEn() != null ? m.getOcurridoEn() : m.getCreatedAt();
        return que + " · " + persona + " · " + cuando.format(HORA);
    }

    private static int seccion(Sheet sheet, int r, Estilos e, String etiqueta, int totalCol) {
        Row row = sheet.createRow(r);
        for (int c = 0; c <= totalCol; c++) celda(row, c, c == 0 ? etiqueta : "", e.seccion);
        return r + 1;
    }

    /** Renglon cuyo total es la suma de los turnos. */
    private static int linea(Sheet sheet, int r, Estilos e, boolean fuerte, String etiqueta, List<CorteCaja> cortes,
                             Function<CorteCaja, BigDecimal> valor) {
        return linea(sheet, r, e, fuerte, etiqueta, cortes, valor, suma(cortes, valor));
    }

    /** Renglon: la etiqueta, el valor de cada turno y el total. @return el siguiente renglon */
    private static int linea(Sheet sheet, int r, Estilos e, boolean fuerte, String etiqueta, List<CorteCaja> cortes,
                             Function<CorteCaja, BigDecimal> valor, BigDecimal total) {
        Row row = sheet.createRow(r);
        celda(row, 0, etiqueta, fuerte ? e.negrita : e.texto);
        for (int i = 0; i < cortes.size(); i++) dinero(row, i + 1, fuerte ? e.dineroNegrita : e.dinero, valor.apply(cortes.get(i)));
        dinero(row, cortes.size() + 1, e.dineroNegrita, total);
        return r + 1;
    }

    private static BigDecimal suma(Collection<CorteCaja> cortes, Function<CorteCaja, BigDecimal> valor) {
        return cortes.stream().map(valor).map(ReporteCajaExcelService::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void celdaContado(Row row, int col, Estilos e, CellStyle estilo, BigDecimal monto) {
        if (monto != null) dinero(row, col, estilo, monto);
        else celda(row, col, "No contado", e.texto);
    }

    private static void fila(Sheet sheet, int r, Estilos e, String etiqueta, String valor) {
        Row row = sheet.createRow(r);
        celda(row, 0, etiqueta, e.negrita);
        celda(row, 1, valor, e.texto);
    }

    private static String nombreCaja(CorteCaja c) {
        return c.getCajaRegistradora() != null ? c.getCajaRegistradora().getNombre() : "—";
    }

    /** El dia del reporte, o el rango si sus turnos abarcan mas de uno. */
    private static String diaDelReporte(List<CorteCaja> cortes) {
        LocalDate desde = cortes.get(0).getAbiertoEn().toLocalDate();
        LocalDateTime cerrado = cortes.get(cortes.size() - 1).getCerradoEn();
        LocalDate hasta = cerrado != null ? cerrado.toLocalDate() : desde;
        return desde.equals(hasta) ? desde.format(DIA) : desde.format(DIA) + " a " + hasta.format(DIA);
    }

    /** Horario del turno; con fechas si no abrio y cerro el mismo dia. */
    private static String horario(CorteCaja c) {
        LocalDateTime abierto = c.getAbiertoEn(), cerrado = c.getCerradoEn();
        if (cerrado == null) return abierto.format(FMT);
        return abierto.toLocalDate().equals(cerrado.toLocalDate())
                ? abierto.format(HORA) + " a " + cerrado.format(HORA)
                : abierto.format(FMT) + " a " + cerrado.format(FMT);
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

        encabezado(sheet, r++, e, "FOLIO", "FECHA", "CLIENTE", "DETALLE", "MÉTODO", "VENDEDOR", "DESCUENTO", "TOTAL");
        for (Map.Entry<CorteCaja, List<Venta>> entry : ventasPorCorte.entrySet()) {
            for (Venta v : entry.getValue()) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(v.getId());
                row.createCell(1).setCellValue(v.getCreatedAt() != null ? v.getCreatedAt().format(FMT) : "—");
                row.createCell(2).setCellValue(v.getClienteNombre() != null && !v.getClienteNombre().isBlank() ? v.getClienteNombre() : "—");
                row.createCell(3).setCellValue(detalleVenta(v));
                row.createCell(4).setCellValue(metodo(v.getMetodoPago()));
                row.createCell(5).setCellValue(entry.getKey().getUsuario().getNombre());
                dinero(row, 6, e, v.getDescuento());
                dinero(row, 7, e, v.getTotal());
            }
        }
        autoajustar(sheet, 8);
    }

    /** Articulos de una venta, resumidos para la columna DETALLE: "2× Proteína, 1× Shaker". */
    private static String detalleVenta(Venta v) {
        if (v.getItems() == null || v.getItems().isEmpty()) return "—";
        return v.getItems().stream()
                .map(it -> it.getCantidad() + "× " + (it.getArticuloNombre() != null ? it.getArticuloNombre() : "artículo"))
                .collect(Collectors.joining(", "));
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

    /** Anticipos por transferencia del dia del reporte (por la fecha de solicitud del apartado). */
    private List<ApartadoPlan> anticiposTransferencia(List<CorteCaja> cortes) {
        Long centroId = cortes.get(0).getCentro().getId();
        LocalDate d0 = cortes.get(0).getAbiertoEn().toLocalDate();
        LocalDateTime cerradoUlt = cortes.get(cortes.size() - 1).getCerradoEn();
        LocalDate d1 = cerradoUlt != null ? cerradoUlt.toLocalDate() : LocalDate.now();
        return apartadoPlanRepository.anticiposTransferenciaEntre(centroId, d0.atStartOfDay(), d1.plusDays(1).atStartOfDay());
    }

    /** Hoja informativa: anticipos de apartado de plan por transferencia (no entran al corte). */
    private void anticiposSheet(Sheet sheet, Estilos e, List<ApartadoPlan> anticipos) {
        int r = 0;
        celda(sheet.createRow(r++), 0, "ANTICIPOS DE APARTADO POR TRANSFERENCIA (informativo)", e.titulo);
        celda(sheet.createRow(r++), 0, "No entran al corte ni al efectivo; se validan por separado. Incluye validados y pendientes.", e.texto);
        r++;
        encabezado(sheet, r++, e, "FECHA", "CLIENTE", "PLAN", "MONTO", "ESTADO");
        BigDecimal total = BigDecimal.ZERO;
        for (ApartadoPlan a : anticipos) {
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(a.getSolicitadoEn() != null ? a.getSolicitadoEn().format(FMT) : "—");
            row.createCell(1).setCellValue(a.getClienteNombre() != null ? a.getClienteNombre() : "—");
            row.createCell(2).setCellValue(a.getPlanNombreSnapshot() != null ? a.getPlanNombreSnapshot() : "—");
            dinero(row, 3, e, a.getMontoAnticipo());
            row.createCell(4).setCellValue(a.anticipoCobrado() ? "Validado" : "Pendiente de validar");
            total = total.add(nz(a.getMontoAnticipo()));
        }
        Row totalRow = sheet.createRow(r);
        celda(totalRow, 0, "TOTAL", e.negrita);
        dinero(totalRow, 3, e.dineroNegrita, total);
        autoajustar(sheet, 5);
    }

    private static String metodo(MetodoPago mp) {
        return switch (mp) {
            case EFECTIVO -> "EFECTIVO";
            case TARJETA -> "TARJETA";
            case TRANSFERENCIA -> "TRANSFERENCIA";
            case OTRO -> "OTRO";
            case CREDITO -> "CRÉDITO";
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
        dinero(row, col, e.dinero, valor);
    }

    private static void dinero(Row row, int col, CellStyle estilo, BigDecimal valor) {
        Cell cell = row.createCell(col);
        cell.setCellValue(nz(valor).doubleValue());
        cell.setCellStyle(estilo);
    }

    private static void autoajustar(Sheet sheet, int columnas) {
        for (int i = 0; i < columnas; i++) sheet.autoSizeColumn(i);
    }

    private static final class Estilos {
        final CellStyle encabezado;
        final CellStyle negrita;
        final CellStyle dinero;
        final CellStyle dineroNegrita;
        final CellStyle titulo;
        final CellStyle encabezadoDerecha;
        final CellStyle seccion;
        final CellStyle texto;
        final CellStyle ajustado;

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

            dineroNegrita = wb.createCellStyle();
            dineroNegrita.cloneStyleFrom(dinero);
            dineroNegrita.setFont(bold);

            Font grande = wb.createFont();
            grande.setBold(true);
            grande.setFontHeightInPoints((short) 14);
            titulo = wb.createCellStyle();
            titulo.setFont(grande);

            encabezadoDerecha = wb.createCellStyle();
            encabezadoDerecha.cloneStyleFrom(encabezado);
            encabezadoDerecha.setAlignment(HorizontalAlignment.RIGHT);
            encabezadoDerecha.setVerticalAlignment(VerticalAlignment.CENTER);
            encabezadoDerecha.setWrapText(true);

            seccion = wb.createCellStyle();
            seccion.setFont(bold);
            seccion.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            seccion.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            texto = wb.createCellStyle();

            ajustado = wb.createCellStyle();
            ajustado.setWrapText(true);
            ajustado.setVerticalAlignment(VerticalAlignment.TOP);
        }
    }
}
