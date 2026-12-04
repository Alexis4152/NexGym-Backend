package com.nexora.sport.service;

import com.nexora.sport.dto.reportes.ReporteTablaDtos.Columna;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.Grafica;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.ReporteDef;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.ReporteTabla;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.Total;
import com.nexora.sport.dto.reportes.OperacionUsuarioDto;
import com.nexora.sport.dto.reportes.RetencionItemDto;
import com.nexora.sport.dto.reportes.RetencionResumenDto;
import com.nexora.sport.dto.reportes.RiesgoAbandonoItemDto;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.security.PermisoAccessService;
import com.nexora.sport.security.TenantScope;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Reportes detallados": catalogo de reportes tabulares al estilo de nexora-corporacion
 * (ReportService alla). Convive con los tableros de Reportes (Resumen, Finanzas, Tienda...): esos
 * responden "como vamos" con tarjetas y graficas; estos dan el detalle fila por fila, exportable.
 *
 * Reglas de negocio iguales a las de los tableros, para que los numeros cuadren:
 *  - Dinero que entra/sale = movimientos_financieros no anulados y APROBADOS (misma fuente unica que
 *    ReporteFinancieroService).
 *  - Ventas de tienda = ventas COMPLETADAS (las canceladas se informan aparte).
 *  - Pagos de membresia validos = estado VALIDO.
 *  - Credito (fiado): saldo = cargos + intereses - abonos no cancelados (MovimientoCreditoRepository#saldo).
 * Todo se limita al centro del actor (TenantScope); la sucursal es un filtro opcional en los reportes
 * cuyas tablas la registran. Los reportes de dinero piden ademas REPORTES_FINANCIEROS, igual que
 * los endpoints de Finanzas del ReporteController.
 */
@Service
public class ReporteCatalogoService {

    private static final String FIN = "REPORTES_FINANCIEROS";
    /** Limite de filas por reporte: protege al servidor y al navegador en periodos enormes. */
    private static final int MAX_FILAS = 20_000;
    private static final long MAX_DIAS = 3700;

    private static final String BASE_DINERO = "Movimientos de dinero aprobados y no anulados (la misma fuente que Finanzas): "
            + "mensualidades, ventas de tienda, abonos de crédito, clases particulares y gastos. Las ventas o membresías a crédito "
            + "no cuentan como ingreso hasta que se abonan.";

    private record Def(String tipo, String titulo, String grupo, String permiso, String base, boolean usaPeriodo, boolean usaSucursal) {}

    private static final List<Def> CATALOGO = List.of(
            // ---- Ingresos ----
            new Def("ingresos-diarios", "Ingresos diarios", "Ingresos", FIN, BASE_DINERO, true, true),
            new Def("ingresos-mensuales", "Ingresos y egresos mensuales", "Ingresos", FIN, BASE_DINERO + " Margen = neto ÷ ingresos.", true, true),
            new Def("ingresos-por-concepto", "Ingresos y egresos por concepto", "Ingresos", FIN, BASE_DINERO + " Agrupado por la categoría del movimiento.", true, true),
            new Def("ingresos-por-metodo", "Ingresos por método de pago", "Ingresos", FIN, BASE_DINERO + " Solo ingresos.", true, true),
            new Def("ingresos-por-sucursal", "Ingresos por sucursal", "Ingresos", FIN, BASE_DINERO + " Los movimientos sin sucursal se agrupan aparte.", true, false),
            new Def("egresos", "Detalle de gastos", "Ingresos", FIN, "Gastos (egresos) aprobados y no anulados del periodo, con su concepto, proveedor y quién los registró.", true, true),
            // ---- Membresias ----
            new Def("membresias-vendidas", "Membresías vendidas", "Membresías", null, "Membresías contratadas en el periodo (nuevas y renovaciones), por fecha de registro. "
                    + "Las canceladas no se incluyen (ver Cancelaciones). Pagado = pagos válidos, incluidos los cargados a crédito.", true, false),
            new Def("membresias-por-plan", "Membresías por plan", "Membresías", null, "Membresías contratadas en el periodo por plan, sin canceladas. Importe = precio final con descuento.", true, false),
            new Def("renovaciones", "Renovaciones", "Membresías", null, "Membresías registradas en el periodo como renovación de una anterior. "
                    + "Anticipada = empieza a más tardar el día siguiente a que vencía la anterior.", true, false),
            new Def("vencimientos", "Vencimientos", "Membresías", null, "Membresías activas o vencidas cuya fecha de fin cae en el periodo (elige un periodo futuro para ver las próximas). "
                    + "Renovó = el alumno ya tiene otra membresía registrada después de esta.", true, false),
            new Def("vencidas-sin-renovar", "Vencidas sin renovar", "Membresías", null, "Membresías que vencieron dentro del periodo (y antes de hoy) y cuyo alumno no ha registrado otra después. "
                    + "Sirve para llamar a recuperar alumnos.", true, false),
            new Def("cancelaciones", "Cancelaciones de membresía", "Membresías", null, "Membresías canceladas en el periodo, con su motivo y quién las canceló.", true, false),
            // ---- Cobranza ----
            new Def("pagos-membresia", "Pagos de membresías", "Cobranza", FIN, "Pagos válidos de membresía por fecha de pago. Los pagos con método Crédito se cargaron "
                    + "a la cuenta del alumno: no entró dinero en ese momento.", true, false),
            new Def("saldos-membresias", "Saldos pendientes de membresías", "Cobranza", FIN, "Membresías no canceladas con saldo por pagar (precio final menos pagos válidos), al día de hoy.", false, false),
            new Def("creditos-saldos", "Cuentas de crédito", "Cobranza", FIN, "Lo que debe cada alumno en su cuenta de crédito (cargos + intereses − abonos, sin cancelados), al día de hoy.", false, false),
            new Def("creditos-cargos", "Compras a crédito", "Cobranza", FIN, "Cargos a crédito (compras y membresías fiadas) e intereses registrados en el periodo.", true, false),
            new Def("creditos-abonos", "Abonos a crédito", "Cobranza", FIN, "Abonos recibidos a cuentas de crédito en el periodo, sin cancelados.", true, false),
            // ---- Alumnos ----
            new Def("alumnos-altas", "Altas de alumnos", "Alumnos", null, "Alumnos con fecha de ingreso dentro del periodo (sin eliminados).", true, false),
            new Def("alumnos-bajas", "Bajas de alumnos", "Alumnos", null, "Alumnos dados de baja dentro del periodo.", true, false),
            new Def("alumnos-activos", "Alumnos con membresía activa", "Alumnos", null, "Alumnos con una membresía en estado Activa al día de hoy. Un alumno con dos membresías activas aparece dos veces.", false, false),
            new Def("riesgo-abandono", "Alumnos en riesgo de abandono", "Alumnos", null, "Alumnos con membresía activa que llevan los días configurados en el centro sin registrar asistencia (misma regla que el tablero de Alumnos).", false, false),
            new Def("retencion", "Retención", "Alumnos", null, "Membresías que vencieron en el periodo y si el alumno renovó con una nueva que empezó dentro de los "
                    + "días de gracia después del vencimiento (misma regla que tenía el tablero de Alumnos).", true, false),
            new Def("cumpleanos", "Cumpleaños", "Alumnos", null, "Alumnos que cumplen años dentro del periodo (sin eliminados).", true, false),
            // ---- Tienda ----
            new Def("ventas", "Detalle de ventas", "Tienda", null, "Ventas completadas en el periodo. Las canceladas se informan en la nota al pie.", true, true),
            new Def("productos-vendidos", "Productos vendidos", "Tienda", null, "Piezas e importe por producto en ventas completadas. El costo y la utilidad usan el costo ACTUAL del producto "
                    + "(la venta no guarda el costo histórico).", true, true),
            new Def("ventas-por-categoria", "Ventas por categoría", "Tienda", null, "Importe de ventas completadas por categoría del producto. Un producto con varias categorías cuenta solo en la primera.", true, true),
            new Def("ventas-por-vendedor", "Ventas por vendedor", "Tienda", null, "Ventas completadas y canceladas por usuario que las registró.", true, true),
            new Def("ventas-por-metodo", "Ventas por método de pago", "Tienda", null, "Ventas completadas por método de pago (Crédito = fiado a un alumno).", true, true),
            new Def("apartados", "Apartados de la tienda", "Tienda", null, "Apartados de productos solicitados en el periodo, en cualquier estado.", true, false),
            new Def("stock-bajo", "Productos con stock bajo", "Tienda", null, "Productos activos sin existencias o en/abajo de su stock mínimo, al día de hoy.", false, true),
            // ---- Operacion ----
            new Def("asistencias-diarias", "Asistencias por día", "Operación", null, "Asistencias no anuladas por día. Con filtro de sucursal solo cuentan las ligadas a una clase de esa sucursal.", true, true),
            new Def("asistencias-por-disciplina", "Asistencias por disciplina", "Operación", null, "Asistencias no anuladas por disciplina.", true, true),
            new Def("asistencias-por-sucursal", "Asistencias por sucursal", "Operación", null, "Asistencias no anuladas por la sucursal de su clase. "
                    + "Las de acceso libre sin clase no tienen sucursal y se agrupan aparte.", true, false),
            new Def("asistencias-por-hora", "Horas de mayor asistencia", "Operación", null, "Asistencias no anuladas por hora del día en que se registraron.", true, true),
            new Def("ocupacion-clases", "Ocupación de clases", "Operación", null, "Por clase activa: sesiones que hubo en el periodo según su día de la semana (sin descontar días inhábiles), "
                    + "asistencias, promedio por sesión y ocupación = promedio ÷ capacidad.", true, true),
            new Def("instructores", "Desempeño de instructores", "Operación", null, "Clases activas, asistencias y alumnos distintos por instructor en el periodo.", true, true),
            new Def("operacion-usuarios", "Operación por usuario", "Operación", null, "Por usuario: ventas de tienda completadas y pagos de membresía válidos que registró en el periodo.", true, false),
            new Def("cortes-caja", "Cortes de caja", "Operación", FIN, "Cortes abiertos en el periodo con lo vendido, lo cobrado en membresías, gastos y la diferencia del arqueo.", true, true),
            // ---- Indicadores ----
            new Def("comparacion-periodos", "Comparación de periodos", "Indicadores", FIN, "Periodo seleccionado contra el inmediato anterior de la misma duración.", true, true));

    private final NamedParameterJdbcTemplate jdbc;
    private final TenantScope tenantScope;
    private final PermisoAccessService permisoAccess;
    private final ReporteAlumnoService alumnoService;
    private final ReporteOperacionService operacionService;

    public ReporteCatalogoService(NamedParameterJdbcTemplate jdbc, TenantScope tenantScope, PermisoAccessService permisoAccess,
                                  ReporteAlumnoService alumnoService, ReporteOperacionService operacionService) {
        this.jdbc = jdbc;
        this.tenantScope = tenantScope;
        this.permisoAccess = permisoAccess;
        this.alumnoService = alumnoService;
        this.operacionService = operacionService;
    }

    public List<ReporteDef> disponibles() {
        return CATALOGO.stream().filter(this::permitido)
                .map(d -> new ReporteDef(d.tipo(), d.titulo(), d.grupo(), d.base(), d.usaPeriodo(), d.usaSucursal())).toList();
    }

    private boolean permitido(Def d) {
        return d.permiso() == null || permisoAccess.check(d.permiso());
    }

    private Def def(String tipo) {
        Def d = CATALOGO.stream().filter(r -> r.tipo().equals(tipo)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Reporte desconocido"));
        if (!permitido(d)) throw new AccessDeniedException("No tienes permiso para ver este reporte");
        return d;
    }

    @Transactional(readOnly = true)
    public ReporteTabla generar(Usuario actor, String tipo, LocalDate from, LocalDate to, Long sucursalId) {
        Def d = def(tipo);
        Long centroId = tenantScope.scopeId(actor);
        LocalDate hoy = LocalDate.now();
        LocalDate f = from != null ? from : hoy.withDayOfMonth(1);
        LocalDate t = to != null ? to : hoy;
        if (t.isBefore(f)) throw new IllegalArgumentException("El periodo termina antes de empezar");
        if (ChronoUnit.DAYS.between(f, t) > MAX_DIAS) throw new IllegalArgumentException("El periodo máximo es de 10 años");

        Long suc = d.usaSucursal() ? sucursalId : null;
        String sucursalNombre = null;
        if (suc != null) {
            List<String> nombres = jdbc.queryForList("SELECT nombre FROM sucursales WHERE id = :s AND centro_id = :c",
                    new MapSqlParameterSource("s", suc).addValue("c", centroId), String.class);
            if (nombres.isEmpty()) throw new IllegalArgumentException("Sucursal no válida");
            sucursalNombre = nombres.get(0);
        }

        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("c", centroId)
                .addValue("f", f).addValue("t", t)
                .addValue("ft", f.atStartOfDay()).addValue("tt", t.plusDays(1).atStartOfDay())
                .addValue("hoy", hoy)
                .addValue("s", suc, Types.BIGINT)
                .addValue("lim", MAX_FILAS);

        Resultado r = switch (tipo) {
            case "ingresos-diarios" -> ingresosDiarios(p);
            case "ingresos-mensuales" -> ingresosMensuales(p);
            case "ingresos-por-concepto" -> ingresosPorConcepto(p);
            case "ingresos-por-metodo" -> ingresosPorMetodo(p);
            case "ingresos-por-sucursal" -> ingresosPorSucursal(p);
            case "egresos" -> egresos(p);
            case "membresias-vendidas" -> membresiasVendidas(p);
            case "membresias-por-plan" -> membresiasPorPlan(p);
            case "renovaciones" -> renovaciones(p);
            case "vencimientos" -> vencimientos(p, false);
            case "vencidas-sin-renovar" -> vencimientos(p, true);
            case "cancelaciones" -> cancelaciones(p);
            case "pagos-membresia" -> pagosMembresia(p);
            case "saldos-membresias" -> saldosMembresias(p);
            case "creditos-saldos" -> creditosSaldos(p);
            case "creditos-cargos" -> creditosMovimientos(p, false);
            case "creditos-abonos" -> creditosMovimientos(p, true);
            case "alumnos-altas" -> alumnosAltasBajas(p, true);
            case "alumnos-bajas" -> alumnosAltasBajas(p, false);
            case "alumnos-activos" -> alumnosActivos(p);
            case "riesgo-abandono" -> riesgoAbandono(actor);
            case "retencion" -> retencion(actor, f, t);
            case "cumpleanos" -> cumpleanos(p);
            case "ventas" -> ventas(p);
            case "productos-vendidos" -> productosVendidos(p);
            case "ventas-por-categoria" -> ventasPorCategoria(p);
            case "ventas-por-vendedor" -> ventasPorVendedor(p);
            case "ventas-por-metodo" -> ventasPorMetodo(p);
            case "apartados" -> apartados(p);
            case "stock-bajo" -> stockBajo(p);
            case "asistencias-diarias" -> asistenciasDiarias(p);
            case "asistencias-por-disciplina" -> asistenciasPorDisciplina(p);
            case "asistencias-por-sucursal" -> asistenciasPorSucursal(p);
            case "asistencias-por-hora" -> asistenciasPorHora(p);
            case "operacion-usuarios" -> operacionUsuarios(actor, f, t);
            case "ocupacion-clases" -> ocupacionClases(p);
            case "instructores" -> instructores(p);
            case "cortes-caja" -> cortesCaja(p);
            case "comparacion-periodos" -> comparacion(p, f, t);
            default -> throw new IllegalArgumentException("Reporte desconocido");
        };

        List<Map<String, Object>> filas = r.filas.stream().map(ReporteCatalogoService::normalizar).toList();
        if (filas.size() >= MAX_FILAS) {
            r.notas.add("Se muestran solo las primeras " + MAX_FILAS + " filas: acota el periodo para ver el resto.");
        }
        return new ReporteTabla(d.tipo(), d.titulo(), d.grupo(), d.base(), f, t, d.usaPeriodo(), d.usaSucursal(), sucursalNombre,
                r.columnas, filas, totales(r.columnas, filas), r.grafica, r.notas);
    }

    // ------------------------------------------------------------------ Ingresos

    /** Movimientos de dinero validos del centro en el periodo (y de la sucursal, si se filtro). */
    private static final String MF = """
            mf AS (SELECT * FROM movimientos_financieros
                   WHERE centro_id = :c AND anulado = false AND estado_aprobacion = 'APROBADO'
                     AND fecha BETWEEN :f AND :t AND (CAST(:s AS bigint) IS NULL OR sucursal_id = :s))
            """;

    private Resultado ingresosDiarios(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                SELECT d::date AS dia,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'INGRESO'), 0) AS ingresos,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'EGRESO'), 0) AS egresos,
                       COALESCE(SUM(CASE WHEN mf.tipo = 'INGRESO' THEN mf.monto WHEN mf.tipo = 'EGRESO' THEN -mf.monto END), 0) AS neto,
                       COUNT(mf.id) AS movimientos
                FROM generate_series(CAST(:f AS date), CAST(:t AS date), interval '1 day') d
                LEFT JOIN mf ON mf.fecha = d::date
                GROUP BY d ORDER BY d""", p);
        return new Resultado(List.of(c("dia", "Día", "date"), c("ingresos", "Ingresos", "money"), c("egresos", "Egresos", "money"),
                c("neto", "Neto", "money"), c("movimientos", "Movimientos", "count")), filas,
                grafica(filas, "dia", List.of("ingresos", "egresos"), List.of("Ingresos", "Egresos"), "money", "bar", 0));
    }

    private Resultado ingresosMensuales(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                , x AS (
                  SELECT m::date AS m,
                         COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'INGRESO'), 0) AS ingresos,
                         COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'EGRESO'), 0) AS egresos
                  FROM generate_series(date_trunc('month', CAST(:f AS date)), date_trunc('month', CAST(:t AS date)), interval '1 month') m
                  LEFT JOIN mf ON date_trunc('month', mf.fecha) = m
                  GROUP BY m)
                SELECT to_char(m, 'YYYY-MM') AS mes, ingresos, egresos, ingresos - egresos AS neto,
                       CASE WHEN ingresos > 0 THEN ROUND(100 * (ingresos - egresos) / ingresos, 1) END AS margen
                FROM x ORDER BY m""", p);
        return new Resultado(List.of(c("mes", "Mes", "text"), c("ingresos", "Ingresos", "money"), c("egresos", "Egresos", "money"),
                c("neto", "Neto", "money"), cn("margen", "Margen", "percent")), filas,
                grafica(filas, "mes", List.of("ingresos", "egresos"), List.of("Ingresos", "Egresos"), "money", "bar", 0));
    }

    private Resultado ingresosPorConcepto(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                SELECT COALESCE(cm.nombre, 'Sin concepto') AS concepto, mf.tipo AS tipo, COUNT(*) AS movimientos,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'INGRESO'), 0) AS ingresos,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'EGRESO'), 0) AS egresos
                FROM mf LEFT JOIN categorias_movimiento cm ON cm.id = mf.categoria_id
                GROUP BY 1, 2 ORDER BY CASE WHEN mf.tipo = 'INGRESO' THEN 0 ELSE 1 END, SUM(mf.monto) DESC""", p);
        List<Map<String, Object>> soloIngresos = filas.stream().filter(f -> "INGRESO".equals(f.get("tipo"))).toList();
        return new Resultado(List.of(c("concepto", "Concepto", "enum"), c("tipo", "Tipo", "enum"), c("movimientos", "Movimientos", "count"),
                c("ingresos", "Ingresos", "money"), c("egresos", "Egresos", "money")), filas,
                grafica(soloIngresos, "concepto", List.of("ingresos"), List.of("Ingresos"), "money", "hbar", 15));
    }

    private Resultado ingresosPorMetodo(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                SELECT COALESCE(mf.metodo_pago, 'SIN_METODO') AS metodo, COUNT(*) AS movimientos, SUM(mf.monto) AS monto
                FROM mf WHERE mf.tipo = 'INGRESO' GROUP BY 1 ORDER BY 3 DESC""", p);
        return new Resultado(List.of(c("metodo", "Método de pago", "enum"), c("movimientos", "Movimientos", "count"), c("monto", "Monto", "money")),
                filas, grafica(filas, "metodo", List.of("monto"), List.of("Monto"), "money", "hbar", 15));
    }

    private Resultado ingresosPorSucursal(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                SELECT COALESCE(s.nombre, 'Sin sucursal') AS sucursal,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'INGRESO'), 0) AS ingresos,
                       COALESCE(SUM(mf.monto) FILTER (WHERE mf.tipo = 'EGRESO'), 0) AS egresos,
                       COALESCE(SUM(CASE WHEN mf.tipo = 'INGRESO' THEN mf.monto ELSE -mf.monto END), 0) AS neto,
                       COUNT(*) AS movimientos
                FROM mf LEFT JOIN sucursales s ON s.id = mf.sucursal_id
                GROUP BY 1 ORDER BY 2 DESC""", p);
        return new Resultado(List.of(c("sucursal", "Sucursal", "enum"), c("ingresos", "Ingresos", "money"), c("egresos", "Egresos", "money"),
                c("neto", "Neto", "money"), c("movimientos", "Movimientos", "count")), filas,
                grafica(filas, "sucursal", List.of("ingresos", "egresos"), List.of("Ingresos", "Egresos"), "money", "bar", 0));
    }

    private Resultado egresos(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + MF + """
                SELECT mf.fecha, COALESCE(cm.nombre, 'Sin concepto') AS concepto, mf.descripcion, pr.nombre AS proveedor,
                       mf.metodo_pago AS metodo, s.nombre AS sucursal, u.nombre AS registro, mf.monto
                FROM mf LEFT JOIN categorias_movimiento cm ON cm.id = mf.categoria_id
                LEFT JOIN proveedores pr ON pr.id = mf.proveedor_id
                LEFT JOIN sucursales s ON s.id = mf.sucursal_id
                LEFT JOIN usuarios u ON u.id = mf.registrado_por
                WHERE mf.tipo = 'EGRESO' ORDER BY mf.fecha DESC, mf.id DESC LIMIT :lim""", p);
        Resultado r = new Resultado(List.of(c("fecha", "Fecha", "date"), c("concepto", "Concepto", "enum"), c("descripcion", "Descripción", "text"),
                c("proveedor", "Proveedor", "text"), c("metodo", "Método", "enum"), c("sucursal", "Sucursal", "text"),
                c("registro", "Registró", "text"), c("monto", "Monto", "money")), filas, null);
        Long pendientes = jdbc.queryForObject("""
                SELECT COUNT(*) FROM movimientos_financieros WHERE centro_id = :c AND tipo = 'EGRESO' AND anulado = false
                  AND estado_aprobacion = 'PENDIENTE' AND fecha BETWEEN :f AND :t AND (CAST(:s AS bigint) IS NULL OR sucursal_id = :s)""", p, Long.class);
        if (pendientes != null && pendientes > 0) r.notas.add(pendientes + " gasto(s) del periodo siguen pendientes de aprobación y no se incluyen.");
        return r;
    }

    // ------------------------------------------------------------------ Membresias

    private static final String PAGADO = " LEFT JOIN (SELECT membresia_id, SUM(monto) AS pagado FROM pagos_membresia WHERE estado = 'VALIDO' GROUP BY 1) pg ON pg.membresia_id = m.id ";

    private Resultado membresiasVendidas(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT m.created_at AS fecha, a.nombre AS alumno, m.plan_nombre_snapshot AS plan,
                       CASE WHEN m.membresia_anterior_id IS NULL THEN 'NUEVA' ELSE 'RENOVACION' END AS tipo,
                       COALESCE(m.precio_original, m.precio_final) AS precio, COALESCE(m.descuento, 0) AS descuento, m.precio_final AS importe,
                       COALESCE(pg.pagado, 0) AS pagado, GREATEST(m.precio_final - COALESCE(pg.pagado, 0), 0) AS saldo, m.estado
                FROM membresias m JOIN alumnos a ON a.id = m.alumno_id
                """ + PAGADO + """
                WHERE m.centro_id = :c AND m.estado <> 'CANCELADA' AND m.created_at >= :ft AND m.created_at < :tt
                ORDER BY m.created_at DESC LIMIT :lim""", p);
        Resultado r = new Resultado(List.of(c("fecha", "Fecha", "datetime"), c("alumno", "Alumno", "text"), c("plan", "Plan", "text"),
                c("tipo", "Tipo", "enum"), c("precio", "Precio", "money"), c("descuento", "Descuento", "money"), c("importe", "Importe", "money"),
                c("pagado", "Pagado", "money"), c("saldo", "Saldo", "money"), c("estado", "Estado", "enum")), filas, null);
        // "Cobrado vs. contratado" del antiguo tablero de Membresias: lo que entro en el periodo por pagos de
        // membresia (de cualquier membresia, sin los cargados a credito) frente a lo contratado en el periodo.
        BigDecimal cobrado = jdbc.queryForObject("""
                SELECT COALESCE(SUM(pm.monto), 0) FROM pagos_membresia pm JOIN membresias m ON m.id = pm.membresia_id
                WHERE m.centro_id = :c AND pm.estado = 'VALIDO' AND pm.metodo_pago <> 'CREDITO' AND pm.fecha BETWEEN :f AND :t""", p, BigDecimal.class);
        BigDecimal contratado = filas.stream().map(fl -> dec(fl.get("importe"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        long nuevas = filas.stream().filter(fl -> "NUEVA".equals(fl.get("tipo"))).count();
        r.notas.add("Contratado en el periodo: $" + contratado.setScale(2, RoundingMode.HALF_UP) + " (" + nuevas + " nueva(s), "
                + (filas.size() - nuevas) + " renovación(es)). Cobrado en el periodo por pagos de membresía (de cualquier fecha de contratación, "
                + "sin los cargados a crédito): $" + dec(cobrado).setScale(2, RoundingMode.HALF_UP) + ".");
        return r;
    }

    private Resultado membresiasPorPlan(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT m.plan_nombre_snapshot AS plan, COUNT(*) AS vendidas,
                       COUNT(*) FILTER (WHERE m.membresia_anterior_id IS NULL) AS nuevas,
                       COUNT(*) FILTER (WHERE m.membresia_anterior_id IS NOT NULL) AS renovaciones,
                       COALESCE(SUM(m.descuento), 0) AS descuentos, COALESCE(SUM(m.precio_final), 0) AS importe,
                       ROUND(AVG(m.precio_final), 2) AS promedio
                FROM membresias m
                WHERE m.centro_id = :c AND m.estado <> 'CANCELADA' AND m.created_at >= :ft AND m.created_at < :tt
                GROUP BY 1 ORDER BY importe DESC""", p);
        return new Resultado(List.of(c("plan", "Plan", "text"), c("vendidas", "Vendidas", "count"), c("nuevas", "Nuevas", "count"),
                c("renovaciones", "Renovaciones", "count"), c("descuentos", "Descuentos", "money"), c("importe", "Importe", "money"),
                cn("promedio", "Precio promedio", "money")), filas,
                grafica(filas, "plan", List.of("importe"), List.of("Importe"), "money", "hbar", 15));
    }

    private Resultado renovaciones(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT m.created_at AS fecha, a.nombre AS alumno, ant.plan_nombre_snapshot AS plan_anterior, ant.fecha_fin AS vencia,
                       m.plan_nombre_snapshot AS plan_nuevo, m.fecha_inicio AS inicio,
                       CASE WHEN ant.fecha_fin IS NULL OR m.fecha_inicio IS NULL OR m.fecha_inicio <= ant.fecha_fin + 1
                            THEN 'ANTICIPADA' ELSE 'TARDIA' END AS momento,
                       CASE WHEN ant.plan_id = m.plan_id THEN 'SI' ELSE 'NO' END AS mismo_plan,
                       m.precio_final AS importe
                FROM membresias m JOIN membresias ant ON ant.id = m.membresia_anterior_id JOIN alumnos a ON a.id = m.alumno_id
                WHERE m.centro_id = :c AND m.created_at >= :ft AND m.created_at < :tt
                ORDER BY m.created_at DESC LIMIT :lim""", p);
        Resultado r = new Resultado(List.of(c("fecha", "Fecha", "datetime"), c("alumno", "Alumno", "text"), c("plan_anterior", "Plan anterior", "text"),
                c("vencia", "Vencía", "date"), c("plan_nuevo", "Plan nuevo", "text"), c("inicio", "Inicio", "date"),
                c("momento", "Momento", "enum"), c("mismo_plan", "Mismo plan", "enum"), c("importe", "Importe", "money")), filas, null);
        if (!filas.isEmpty()) {
            long mismo = filas.stream().filter(fl -> "SI".equals(fl.get("mismo_plan"))).count();
            long anticipadas = filas.stream().filter(fl -> "ANTICIPADA".equals(fl.get("momento"))).count();
            r.notas.add("Mismo plan: " + mismo + " · Cambio de plan: " + (filas.size() - mismo)
                    + " · Anticipadas: " + anticipadas + " · Tardías: " + (filas.size() - anticipadas) + ".");
        }
        return r;
    }

    private Resultado vencimientos(MapSqlParameterSource p, boolean soloSinRenovar) {
        String renovo = """
                EXISTS (SELECT 1 FROM membresias n WHERE n.alumno_id = m.alumno_id AND n.id <> m.id AND n.estado <> 'CANCELADA'
                          AND (n.membresia_anterior_id = m.id OR n.created_at > m.created_at))""";
        String where = soloSinRenovar
                ? " AND m.fecha_fin < CAST(:hoy AS date) AND a.deleted_at IS NULL AND NOT " + renovo
                : "";
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT m.fecha_fin AS vence, a.nombre AS alumno, a.telefono, a.email, m.plan_nombre_snapshot AS plan, m.estado,
                       (m.fecha_fin - CAST(:hoy AS date)) AS dias,
                       CASE WHEN """ + " " + renovo + " " + """
                        THEN 'SI' ELSE 'NO' END AS renovo
                FROM membresias m JOIN alumnos a ON a.id = m.alumno_id
                WHERE m.centro_id = :c AND m.estado IN ('ACTIVA', 'VENCIDA') AND m.fecha_fin BETWEEN :f AND :t""" + where + " " + """
                 ORDER BY m.fecha_fin, a.nombre LIMIT :lim""", p);
        List<Columna> cols = new ArrayList<>(List.of(c("vence", soloSinRenovar ? "Venció" : "Vence", "date"), c("alumno", "Alumno", "text"),
                c("telefono", "Teléfono", "text"), c("email", "Correo", "text"), c("plan", "Plan", "text"), c("estado", "Estado", "enum"),
                cn("dias", soloSinRenovar ? "Días vencida" : "Días para vencer", "count")));
        if (soloSinRenovar) {
            filas.forEach(f -> {
                Object dias = f.get("dias");
                if (dias instanceof Number n) f.put("dias", -n.intValue());
                f.remove("renovo");
            });
        } else {
            cols.add(c("renovo", "Renovó", "enum"));
        }
        return new Resultado(cols, filas, null);
    }

    private Resultado cancelaciones(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT m.cancelada_en AS fecha, a.nombre AS alumno, m.plan_nombre_snapshot AS plan, m.cancelada_motivo AS motivo,
                       u.nombre AS cancelo, m.precio_final AS importe, COALESCE(pg.pagado, 0) AS pagado
                FROM membresias m JOIN alumnos a ON a.id = m.alumno_id LEFT JOIN usuarios u ON u.id = m.cancelada_por
                """ + PAGADO + """
                WHERE m.centro_id = :c AND m.estado = 'CANCELADA' AND m.cancelada_en >= :ft AND m.cancelada_en < :tt
                ORDER BY m.cancelada_en DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("fecha", "Fecha", "datetime"), c("alumno", "Alumno", "text"), c("plan", "Plan", "text"),
                c("motivo", "Motivo", "text"), c("cancelo", "Canceló", "text"), c("importe", "Importe", "money"), c("pagado", "Pagado", "money")), filas, null);
    }

    // ------------------------------------------------------------------ Cobranza

    private Resultado pagosMembresia(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT pm.fecha, a.nombre AS alumno, m.plan_nombre_snapshot AS plan, pm.metodo_pago AS metodo, u.nombre AS registro, pm.monto
                FROM pagos_membresia pm JOIN membresias m ON m.id = pm.membresia_id JOIN alumnos a ON a.id = m.alumno_id
                LEFT JOIN usuarios u ON u.id = pm.registrado_por
                WHERE m.centro_id = :c AND pm.estado = 'VALIDO' AND pm.fecha BETWEEN :f AND :t
                ORDER BY pm.fecha DESC, pm.id DESC LIMIT :lim""", p);
        Resultado r = new Resultado(List.of(c("fecha", "Fecha", "date"), c("alumno", "Alumno", "text"), c("plan", "Plan", "text"),
                c("metodo", "Método", "enum"), c("registro", "Registró", "text"), c("monto", "Monto", "money")), filas, null);
        BigDecimal credito = filas.stream().filter(f -> "CREDITO".equals(f.get("metodo"))).map(f -> dec(f.get("monto"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (credito.signum() > 0) r.notas.add("De este total, $" + credito.setScale(2, RoundingMode.HALF_UP) + " se cargaron a crédito (no entró dinero).");
        return r;
    }

    private Resultado saldosMembresias(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT a.nombre AS alumno, a.telefono, m.plan_nombre_snapshot AS plan, m.estado, m.fecha_fin AS vence,
                       m.precio_final AS precio, COALESCE(pg.pagado, 0) AS pagado, m.precio_final - COALESCE(pg.pagado, 0) AS saldo
                FROM membresias m JOIN alumnos a ON a.id = m.alumno_id
                """ + PAGADO + """
                WHERE m.centro_id = :c AND m.estado <> 'CANCELADA' AND m.precio_final - COALESCE(pg.pagado, 0) > 0
                ORDER BY saldo DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("alumno", "Alumno", "text"), c("telefono", "Teléfono", "text"), c("plan", "Plan", "text"),
                c("estado", "Estado", "enum"), c("vence", "Vence", "date"), c("precio", "Precio", "money"), c("pagado", "Pagado", "money"),
                c("saldo", "Saldo", "money")), filas, null);
    }

    private Resultado creditosSaldos(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT a.nombre AS alumno, a.telefono,
                       COALESCE(SUM(cm.monto) FILTER (WHERE cm.tipo = 'CARGO'), 0) AS cargos,
                       COALESCE(SUM(cm.monto) FILTER (WHERE cm.tipo = 'INTERES'), 0) AS intereses,
                       COALESCE(SUM(cm.monto) FILTER (WHERE cm.tipo = 'ABONO'), 0) AS abonos,
                       SUM(CASE WHEN cm.tipo = 'ABONO' THEN -cm.monto ELSE cm.monto END) AS saldo,
                       MAX(cm.created_at) AS ultimo,
                       MAX(cm.created_at) FILTER (WHERE cm.tipo = 'ABONO') AS ultimo_abono
                FROM creditos_movimientos cm JOIN alumnos a ON a.id = cm.alumno_id
                WHERE cm.centro_id = :c AND cm.cancelado = false
                GROUP BY a.id, a.nombre, a.telefono
                HAVING SUM(CASE WHEN cm.tipo = 'ABONO' THEN -cm.monto ELSE cm.monto END) <> 0
                ORDER BY saldo DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("alumno", "Alumno", "text"), c("telefono", "Teléfono", "text"), c("cargos", "Cargos", "money"),
                c("intereses", "Intereses", "money"), c("abonos", "Abonos", "money"), c("saldo", "Debe", "money"),
                c("ultimo", "Último movimiento", "datetime"), c("ultimo_abono", "Último abono", "datetime")), filas,
                grafica(filas, "alumno", List.of("saldo"), List.of("Debe"), "money", "hbar", 15));
    }

    private Resultado creditosMovimientos(MapSqlParameterSource p, boolean abonos) {
        String tipos = abonos ? "('ABONO')" : "('CARGO', 'INTERES')";
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT cm.created_at AS fecha, a.nombre AS alumno, cm.tipo,
                       CASE WHEN cm.venta_id IS NOT NULL THEN 'Venta #' || cm.venta_id
                            WHEN cm.pago_membresia_id IS NOT NULL THEN 'Membresía' ELSE cm.nota END AS concepto,
                       cm.metodo_pago AS metodo, u.nombre AS registro, cm.monto
                FROM creditos_movimientos cm JOIN alumnos a ON a.id = cm.alumno_id LEFT JOIN usuarios u ON u.id = cm.registrado_por
                WHERE cm.centro_id = :c AND cm.cancelado = false AND cm.tipo IN\s""" + tipos + " " + """
                  AND cm.created_at >= :ft AND cm.created_at < :tt
                ORDER BY cm.created_at DESC LIMIT :lim""", p);
        List<Columna> cols = abonos
                ? List.of(c("fecha", "Fecha", "datetime"), c("alumno", "Alumno", "text"), c("metodo", "Método", "enum"),
                        c("registro", "Registró", "text"), c("monto", "Monto", "money"))
                : List.of(c("fecha", "Fecha", "datetime"), c("alumno", "Alumno", "text"), c("tipo", "Tipo", "enum"), c("concepto", "Concepto", "enum"),
                        c("registro", "Registró", "text"), c("monto", "Monto", "money"));
        return new Resultado(cols, filas, null);
    }

    // ------------------------------------------------------------------ Alumnos

    private Resultado alumnosAltasBajas(MapSqlParameterSource p, boolean altas) {
        String sql = altas
                ? """
                  SELECT a.fecha_ingreso AS fecha, a.nombre AS alumno, a.telefono, a.email, a.estado
                  FROM alumnos a WHERE a.centro_id = :c AND a.deleted_at IS NULL AND a.fecha_ingreso BETWEEN :f AND :t
                  ORDER BY a.fecha_ingreso DESC, a.nombre LIMIT :lim"""
                : """
                  SELECT a.fecha_baja AS fecha, a.nombre AS alumno, a.telefono, a.email, a.estado
                  FROM alumnos a WHERE a.centro_id = :c AND a.fecha_baja >= :ft AND a.fecha_baja < :tt
                  ORDER BY a.fecha_baja DESC, a.nombre LIMIT :lim""";
        List<Map<String, Object>> filas = jdbc.queryForList(sql, p);
        return new Resultado(List.of(c("fecha", altas ? "Ingreso" : "Baja", altas ? "date" : "datetime"), c("alumno", "Alumno", "text"),
                c("telefono", "Teléfono", "text"), c("email", "Correo", "text"), c("estado", "Estado", "enum")), filas, null);
    }

    private Resultado alumnosActivos(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT a.nombre AS alumno, a.telefono, m.plan_nombre_snapshot AS plan, m.fecha_inicio AS inicio, m.fecha_fin AS vence,
                       m.clases_restantes
                FROM membresias m JOIN alumnos a ON a.id = m.alumno_id
                WHERE m.centro_id = :c AND m.estado = 'ACTIVA' AND a.deleted_at IS NULL
                ORDER BY a.nombre LIMIT :lim""", p);
        return new Resultado(List.of(c("alumno", "Alumno", "text"), c("telefono", "Teléfono", "text"), c("plan", "Plan", "text"),
                c("inicio", "Inicio", "date"), c("vence", "Vence", "date"), cn("clases_restantes", "Clases restantes", "count")), filas, null);
    }

    private Resultado riesgoAbandono(Usuario actor) {
        List<Map<String, Object>> filas = new ArrayList<>();
        for (RiesgoAbandonoItemDto it : alumnoService.riesgoAbandono(actor)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("alumno", it.alumnoNombre());
            m.put("plan", it.planNombre());
            m.put("disciplinas", it.disciplinas());
            m.put("ultima", it.ultimaAsistencia());
            m.put("dias", it.diasSinAsistir());
            m.put("vence", it.fechaFin());
            filas.add(m);
        }
        return new Resultado(List.of(c("alumno", "Alumno", "text"), c("plan", "Plan", "text"), c("disciplinas", "Disciplinas", "text"),
                c("ultima", "Última asistencia", "date"), cn("dias", "Días sin asistir", "count"), c("vence", "Vence", "date")), filas, null);
    }

    private Resultado retencion(Usuario actor, LocalDate f, LocalDate t) {
        RetencionResumenDto ret = alumnoService.retencion(actor, f, t);
        List<Map<String, Object>> filas = new ArrayList<>();
        for (RetencionItemDto it : ret.detalle()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("vencio", it.fechaFinAnterior());
            m.put("alumno", it.alumnoNombre());
            m.put("plan", it.planAnteriorNombre());
            m.put("renovo", it.renovo() ? "SI" : "NO");
            m.put("nueva", it.fechaNuevaMembresia());
            filas.add(m);
        }
        filas.sort((a, b) -> ((LocalDate) a.get("vencio")).compareTo((LocalDate) b.get("vencio")));
        Resultado r = new Resultado(List.of(c("vencio", "Venció", "date"), c("alumno", "Alumno", "text"), c("plan", "Plan", "text"),
                c("renovo", "Renovó", "enum"), c("nueva", "Inicio de la nueva", "date")), filas, null);
        r.notas.add("Retención: " + ret.retenidos() + " de " + ret.elegibles() + " (" + ret.porcentaje().setScale(1, RoundingMode.HALF_UP)
                + "%). Días de gracia: " + ret.ventanaGraciaDias() + ".");
        return r;
    }

    private Resultado cumpleanos(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT d::date AS fecha, a.nombre AS alumno, EXTRACT(YEAR FROM age(d, a.fecha_nacimiento))::int AS cumple,
                       a.telefono, a.estado
                FROM alumnos a
                JOIN generate_series(CAST(:f AS date), CAST(:t AS date), interval '1 day') d
                  ON to_char(d, 'MM-DD') = to_char(a.fecha_nacimiento, 'MM-DD')
                WHERE a.centro_id = :c AND a.deleted_at IS NULL AND a.fecha_nacimiento IS NOT NULL
                ORDER BY d, a.nombre LIMIT :lim""", p);
        return new Resultado(List.of(c("fecha", "Fecha", "date"), c("alumno", "Alumno", "text"), cn("cumple", "Cumple (años)", "count"),
                c("telefono", "Teléfono", "text"), c("estado", "Estado", "enum")), filas, null);
    }

    // ------------------------------------------------------------------ Tienda

    private static final String VENTAS_RANGO = " v.centro_id = :c AND v.created_at >= :ft AND v.created_at < :tt AND (CAST(:s AS bigint) IS NULL OR v.sucursal_id = :s) ";

    private Resultado ventas(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT v.created_at AS fecha, '#' || v.id AS folio, COALESCE(NULLIF(v.cliente_nombre, ''), ac.nombre) AS cliente,
                       u.nombre AS vendedor, s.nombre AS sucursal, v.metodo_pago AS metodo,
                       (SELECT COALESCE(SUM(vi.cantidad), 0) FROM venta_items vi WHERE vi.venta_id = v.id) AS piezas,
                       COALESCE(v.descuento, 0) AS descuento, v.total
                FROM ventas v LEFT JOIN usuarios u ON u.id = v.usuario_id LEFT JOIN sucursales s ON s.id = v.sucursal_id
                LEFT JOIN alumnos ac ON ac.id = v.alumno_credito_id
                WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                ORDER BY v.created_at DESC LIMIT :lim""", p);
        Resultado r = new Resultado(List.of(c("fecha", "Fecha", "datetime"), c("folio", "Folio", "text"), c("cliente", "Cliente", "text"),
                c("vendedor", "Vendedor", "text"), c("sucursal", "Sucursal", "text"), c("metodo", "Método", "enum"),
                c("piezas", "Piezas", "count"), c("descuento", "Descuento", "money"), c("total", "Total", "money")), filas, null);
        Map<String, Object> canc = jdbc.queryForMap("SELECT COUNT(*) AS n, COALESCE(SUM(v.total), 0) AS total FROM ventas v WHERE v.estado = 'CANCELADA' AND"
                + VENTAS_RANGO, p);
        long n = ((Number) canc.get("n")).longValue();
        if (n > 0) r.notas.add(n + " venta(s) cancelada(s) en el periodo por $" + dec(canc.get("total")).setScale(2, RoundingMode.HALF_UP) + " (no incluidas).");
        return r;
    }

    private Resultado productosVendidos(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT COALESCE(a.nombre, MAX(vi.articulo_nombre)) AS producto, SUM(vi.cantidad) AS piezas, COUNT(DISTINCT v.id) AS ventas,
                       SUM(vi.subtotal) AS importe, SUM(vi.cantidad * COALESCE(a.costo, 0)) AS costo,
                       SUM(vi.subtotal) - SUM(vi.cantidad * COALESCE(a.costo, 0)) AS utilidad,
                       CASE WHEN SUM(vi.subtotal) > 0
                            THEN ROUND(100 * (SUM(vi.subtotal) - SUM(vi.cantidad * COALESCE(a.costo, 0))) / SUM(vi.subtotal), 1) END AS margen
                FROM venta_items vi JOIN ventas v ON v.id = vi.venta_id LEFT JOIN articulos_inventario a ON a.id = vi.articulo_id
                WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                GROUP BY vi.articulo_id, a.nombre ORDER BY importe DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("producto", "Producto", "text"), c("piezas", "Piezas", "count"), c("ventas", "Ventas", "count"),
                c("importe", "Importe", "money"), c("costo", "Costo actual", "money"), c("utilidad", "Utilidad", "money"),
                cn("margen", "Margen", "percent")), filas,
                grafica(filas, "producto", List.of("importe"), List.of("Importe"), "money", "hbar", 15));
    }

    private Resultado ventasPorCategoria(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT COALESCE(ci.nombre, 'Sin categoría') AS categoria, SUM(vi.cantidad) AS piezas, SUM(vi.subtotal) AS importe
                FROM venta_items vi JOIN ventas v ON v.id = vi.venta_id
                LEFT JOIN categorias_inventario ci
                       ON ci.id = (SELECT MIN(ac.categoria_id) FROM articulo_categorias ac WHERE ac.articulo_id = vi.articulo_id)
                WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                GROUP BY 1 ORDER BY importe DESC""", p);
        // Misma regla que VentaItemRepository#ventasPorCategoria: un articulo con varias categorias
        // cuenta solo en la primera, asi los totales suman exactamente lo vendido.
        return new Resultado(List.of(c("categoria", "Categoría", "enum"), c("piezas", "Piezas", "count"), c("importe", "Importe", "money")), filas,
                grafica(filas, "categoria", List.of("importe"), List.of("Importe"), "money", "hbar", 15));
    }

    private Resultado ventasPorVendedor(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT COALESCE(u.nombre, 'Sin usuario') AS vendedor,
                       COUNT(*) FILTER (WHERE v.estado = 'COMPLETADA') AS ventas,
                       COALESCE(SUM(v.total) FILTER (WHERE v.estado = 'COMPLETADA'), 0) AS total,
                       ROUND(AVG(v.total) FILTER (WHERE v.estado = 'COMPLETADA'), 2) AS ticket,
                       COUNT(*) FILTER (WHERE v.estado = 'CANCELADA') AS canceladas,
                       COALESCE(SUM(v.total) FILTER (WHERE v.estado = 'CANCELADA'), 0) AS importe_cancelado
                FROM ventas v LEFT JOIN usuarios u ON u.id = v.usuario_id
                WHERE""" + VENTAS_RANGO + """
                GROUP BY u.id, u.nombre ORDER BY total DESC""", p);
        return new Resultado(List.of(c("vendedor", "Vendedor", "text"), c("ventas", "Ventas", "count"), c("total", "Total", "money"),
                cn("ticket", "Ticket promedio", "money"), c("canceladas", "Canceladas", "count"), c("importe_cancelado", "Importe cancelado", "money")), filas,
                grafica(filas, "vendedor", List.of("total"), List.of("Total"), "money", "hbar", 15));
    }

    private Resultado ventasPorMetodo(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT v.metodo_pago AS metodo, COUNT(*) AS ventas, SUM(v.total) AS total
                FROM ventas v WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                GROUP BY 1 ORDER BY 3 DESC""", p);
        return new Resultado(List.of(c("metodo", "Método de pago", "enum"), c("ventas", "Ventas", "count"), c("total", "Total", "money")), filas,
                grafica(filas, "metodo", List.of("total"), List.of("Total"), "money", "hbar", 15));
    }

    private Resultado apartados(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT ap.solicitado_en AS fecha, '#' || ap.id AS folio, ap.cliente_nombre AS cliente, ap.cliente_telefono AS telefono,
                       ap.estado, ap.expira_en AS expira, ap.total
                FROM apartados ap
                WHERE ap.centro_id = :c AND ap.solicitado_en >= :ft AND ap.solicitado_en < :tt
                ORDER BY ap.solicitado_en DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("fecha", "Solicitado", "datetime"), c("folio", "Folio", "text"), c("cliente", "Cliente", "text"),
                c("telefono", "Teléfono", "text"), c("estado", "Estado", "enum"), c("expira", "Expira", "datetime"), cn("total", "Total", "money")), filas, null);
    }

    private Resultado stockBajo(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT a.nombre AS producto, s.nombre AS sucursal, a.stock, COALESCE(a.stock_minimo, 0) AS minimo,
                       GREATEST(COALESCE(a.stock_minimo, 0) - a.stock, 0) AS faltan, a.precio_venta AS precio
                FROM articulos_inventario a LEFT JOIN sucursales s ON s.id = a.sucursal_id
                WHERE a.centro_id = :c AND a.deleted_at IS NULL AND a.activo = true
                  AND (a.stock <= 0 OR (COALESCE(a.stock_minimo, 0) > 0 AND a.stock <= a.stock_minimo))
                  AND (CAST(:s AS bigint) IS NULL OR a.sucursal_id = :s)
                ORDER BY a.stock, a.nombre LIMIT :lim""", p);
        return new Resultado(List.of(c("producto", "Producto", "text"), c("sucursal", "Sucursal", "text"), cn("stock", "Existencia", "count"),
                cn("minimo", "Mínimo", "count"), c("faltan", "Faltan", "count"), cn("precio", "Precio", "money")), filas, null);
    }

    // ------------------------------------------------------------------ Operacion

    /** Asistencias validas del periodo, con la clase (si la tiene) para la sucursal y la disciplina. */
    private static final String ASI = """
            asi AS (SELECT x.*, cl.sucursal_id AS clase_sucursal_id, COALESCE(x.disciplina_id, cl.disciplina_id) AS disc_id
                    FROM asistencias x LEFT JOIN clases cl ON cl.id = x.clase_id
                    WHERE x.centro_id = :c AND COALESCE(x.anulada, false) = false AND x.fecha BETWEEN :f AND :t
                      AND (CAST(:s AS bigint) IS NULL OR cl.sucursal_id = :s))
            """;

    private Resultado asistenciasDiarias(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + ASI + """
                SELECT d::date AS dia, COUNT(asi.id) AS asistencias, COUNT(DISTINCT asi.alumno_id) AS alumnos
                FROM generate_series(CAST(:f AS date), CAST(:t AS date), interval '1 day') d
                LEFT JOIN asi ON asi.fecha = d::date
                GROUP BY d ORDER BY d""", p);
        return new Resultado(List.of(c("dia", "Día", "date"), c("asistencias", "Asistencias", "count"), cn("alumnos", "Alumnos distintos", "count")), filas,
                grafica(filas, "dia", List.of("asistencias"), List.of("Asistencias"), "count", "bar", 0));
    }

    private Resultado asistenciasPorDisciplina(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + ASI + """
                SELECT COALESCE(di.nombre, 'Sin disciplina') AS disciplina, COUNT(*) AS asistencias, COUNT(DISTINCT asi.alumno_id) AS alumnos
                FROM asi LEFT JOIN disciplinas di ON di.id = asi.disc_id
                GROUP BY 1 ORDER BY 2 DESC""", p);
        return new Resultado(List.of(c("disciplina", "Disciplina", "enum"), c("asistencias", "Asistencias", "count"), cn("alumnos", "Alumnos distintos", "count")), filas,
                grafica(filas, "disciplina", List.of("asistencias"), List.of("Asistencias"), "count", "hbar", 15));
    }

    private Resultado asistenciasPorSucursal(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + ASI + """
                SELECT COALESCE(s.nombre, 'Sin sucursal (acceso libre)') AS sucursal, COUNT(*) AS asistencias, COUNT(DISTINCT asi.alumno_id) AS alumnos
                FROM asi LEFT JOIN sucursales s ON s.id = asi.clase_sucursal_id
                GROUP BY 1 ORDER BY 2 DESC""", p);
        return new Resultado(List.of(c("sucursal", "Sucursal", "enum"), c("asistencias", "Asistencias", "count"), cn("alumnos", "Alumnos distintos", "count")), filas,
                grafica(filas, "sucursal", List.of("asistencias"), List.of("Asistencias"), "count", "hbar", 15));
    }

    private Resultado operacionUsuarios(Usuario actor, LocalDate f, LocalDate t) {
        List<Map<String, Object>> filas = new ArrayList<>();
        for (OperacionUsuarioDto u : operacionService.operacionesPorUsuario(actor, f, t)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("usuario", u.nombre());
            m.put("ventas", u.ventasRegistradas());
            m.put("total_ventas", u.totalVentas());
            m.put("pagos", u.pagosRegistrados());
            m.put("total_pagos", u.totalPagos());
            m.put("total", u.totalVentas().add(u.totalPagos()));
            filas.add(m);
        }
        return new Resultado(List.of(c("usuario", "Usuario", "text"), c("ventas", "Ventas", "count"), c("total_ventas", "Total en ventas", "money"),
                c("pagos", "Pagos de membresía", "count"), c("total_pagos", "Total en pagos", "money"), c("total", "Total", "money")), filas,
                grafica(filas, "usuario", List.of("total_ventas", "total_pagos"), List.of("Total en ventas", "Total en pagos"), "money", "hbar", 15));
    }

    private Resultado asistenciasPorHora(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("WITH " + ASI + """
                SELECT lpad(EXTRACT(HOUR FROM asi.hora)::int::text, 2, '0') || ':00' AS hora, COUNT(*) AS asistencias,
                       ROUND(COUNT(*)::numeric / GREATEST(COUNT(DISTINCT asi.fecha), 1), 1) AS promedio
                FROM asi WHERE asi.hora IS NOT NULL
                GROUP BY 1 ORDER BY 1""", p);
        return new Resultado(List.of(c("hora", "Hora", "text"), c("asistencias", "Asistencias", "count"), cn("promedio", "Promedio por día con asistencia", "number")), filas,
                grafica(filas, "hora", List.of("asistencias"), List.of("Asistencias"), "count", "bar", 0));
    }

    private Resultado ocupacionClases(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                WITH dias AS (SELECT EXTRACT(ISODOW FROM d)::int AS dow FROM generate_series(CAST(:f AS date), CAST(:t AS date), interval '1 day') d),
                cl AS (SELECT cl.*, CASE cl.dia_semana WHEN 'LUNES' THEN 1 WHEN 'MARTES' THEN 2 WHEN 'MIERCOLES' THEN 3 WHEN 'JUEVES' THEN 4
                                                       WHEN 'VIERNES' THEN 5 WHEN 'SABADO' THEN 6 WHEN 'DOMINGO' THEN 7 END AS dow
                       FROM clases cl WHERE cl.centro_id = :c AND cl.activo = true AND (CAST(:s AS bigint) IS NULL OR cl.sucursal_id = :s)),
                x AS (
                  SELECT di.nombre AS disciplina, cl.dia_semana AS dia, cl.dow, cl.hora_inicio,
                         to_char(cl.hora_inicio, 'HH24:MI') || '–' || to_char(cl.hora_fin, 'HH24:MI') AS horario,
                         i.nombre AS instructor, s.nombre AS sucursal, cl.capacidad_maxima AS capacidad,
                         (SELECT COUNT(*) FROM inscripciones_clase ic WHERE ic.clase_id = cl.id AND ic.activa = true) AS inscritos,
                         (SELECT COUNT(*) FROM dias WHERE dias.dow = cl.dow) AS sesiones,
                         (SELECT COUNT(*) FROM asistencias a WHERE a.clase_id = cl.id AND COALESCE(a.anulada, false) = false
                            AND a.fecha BETWEEN :f AND :t) AS asistencias
                  FROM cl LEFT JOIN disciplinas di ON di.id = cl.disciplina_id LEFT JOIN instructores i ON i.id = cl.instructor_id
                  LEFT JOIN sucursales s ON s.id = cl.sucursal_id)
                SELECT disciplina, dia, horario, instructor, sucursal, capacidad, inscritos, sesiones, asistencias,
                       CASE WHEN sesiones > 0 THEN ROUND(asistencias::numeric / sesiones, 1) END AS promedio,
                       CASE WHEN sesiones > 0 AND capacidad > 0 THEN ROUND(100.0 * asistencias / sesiones / capacidad, 1) END AS ocupacion
                FROM x ORDER BY dow, hora_inicio, disciplina""", p);
        return new Resultado(List.of(c("disciplina", "Disciplina", "text"), c("dia", "Día", "enum"), c("horario", "Horario", "text"),
                c("instructor", "Instructor", "text"), c("sucursal", "Sucursal", "text"), cn("capacidad", "Capacidad", "count"),
                cn("inscritos", "Inscritos", "count"), c("sesiones", "Sesiones", "count"), c("asistencias", "Asistencias", "count"),
                cn("promedio", "Promedio por sesión", "number"), cn("ocupacion", "Ocupación", "percent")), filas, null);
    }

    private Resultado instructores(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT i.nombre AS instructor,
                       (SELECT COUNT(*) FROM clases c2 WHERE c2.instructor_id = i.id AND c2.activo = true
                          AND (CAST(:s AS bigint) IS NULL OR c2.sucursal_id = :s)) AS clases,
                       COUNT(a.id) AS asistencias, COUNT(DISTINCT a.alumno_id) AS alumnos
                FROM instructores i
                LEFT JOIN clases cl ON cl.instructor_id = i.id AND (CAST(:s AS bigint) IS NULL OR cl.sucursal_id = :s)
                LEFT JOIN asistencias a ON a.clase_id = cl.id AND COALESCE(a.anulada, false) = false AND a.fecha BETWEEN :f AND :t
                WHERE i.centro_id = :c AND i.activo = true
                GROUP BY i.id, i.nombre ORDER BY asistencias DESC, i.nombre""", p);
        return new Resultado(List.of(c("instructor", "Instructor", "text"), c("clases", "Clases activas", "count"),
                c("asistencias", "Asistencias", "count"), cn("alumnos", "Alumnos distintos", "count")), filas,
                grafica(filas, "instructor", List.of("asistencias"), List.of("Asistencias"), "count", "hbar", 15));
    }

    private Resultado cortesCaja(MapSqlParameterSource p) {
        List<Map<String, Object>> filas = jdbc.queryForList("""
                SELECT cc.abierto_en AS abierto, cc.cerrado_en AS cerrado, cr.nombre AS caja, s.nombre AS sucursal, u.nombre AS cajero, cc.estado,
                       COALESCE(cc.total_ventas, 0) AS ventas,
                       COALESCE(cc.membresias_efectivo, 0) + COALESCE(cc.membresias_tarjeta, 0) + COALESCE(cc.membresias_transferencia, 0)
                         + COALESCE(cc.membresias_otro, 0) AS membresias,
                       COALESCE(cc.gastos, 0) AS gastos, cc.monto_final AS esperado, cc.monto_contado AS contado,
                       cc.diferencia_efectivo AS diferencia, cc.estado_arqueo AS arqueo
                FROM cortes_caja cc LEFT JOIN cajas_registradoras cr ON cr.id = cc.caja_registradora_id
                LEFT JOIN sucursales s ON s.id = cr.sucursal_id LEFT JOIN usuarios u ON u.id = cc.usuario_id
                WHERE cc.centro_id = :c AND cc.abierto_en >= :ft AND cc.abierto_en < :tt
                  AND (CAST(:s AS bigint) IS NULL OR cr.sucursal_id = :s)
                ORDER BY cc.abierto_en DESC LIMIT :lim""", p);
        return new Resultado(List.of(c("abierto", "Abierto", "datetime"), c("cerrado", "Cerrado", "datetime"), c("caja", "Caja", "text"),
                c("sucursal", "Sucursal", "text"), c("cajero", "Cajero", "text"), c("estado", "Estado", "enum"), c("ventas", "Ventas", "money"),
                c("membresias", "Membresías", "money"), c("gastos", "Gastos", "money"), cn("esperado", "Efectivo esperado", "money"),
                cn("contado", "Contado", "money"), c("diferencia", "Diferencia", "money"), c("arqueo", "Arqueo", "enum")), filas, null);
    }

    // ------------------------------------------------------------------ Indicadores

    private Resultado comparacion(MapSqlParameterSource p, LocalDate f, LocalDate t) {
        long dias = ChronoUnit.DAYS.between(f, t) + 1;
        LocalDate pf = f.minusDays(dias);
        LocalDate pt = f.minusDays(1);
        Map<String, Object> actual = metricas(p, f, t);
        Map<String, Object> anterior = metricas(p, pf, pt);
        String[][] indicadores = {
                {"ingresos", "Ingresos", "money"}, {"egresos", "Egresos", "money"}, {"neto", "Neto", "money"},
                {"ventas_total", "Ventas de tienda", "money"}, {"ventas_n", "Número de ventas", "count"},
                {"membresias_importe", "Membresías vendidas (importe)", "money"}, {"membresias_n", "Membresías vendidas", "count"},
                {"altas", "Altas de alumnos", "count"}, {"asistencias", "Asistencias", "count"}};
        List<Map<String, Object>> filas = new ArrayList<>();
        for (String[] ind : indicadores) {
            BigDecimal a = dec(actual.get(ind[0]));
            BigDecimal b = dec(anterior.get(ind[0]));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("indicador", ind[1]);
            m.put("actual", a);
            m.put("anterior", b);
            m.put("variacion", b.signum() == 0 ? null : a.subtract(b).multiply(BigDecimal.valueOf(100)).divide(b.abs(), 1, RoundingMode.HALF_UP));
            m.put("_formato", ind[2]);
            filas.add(m);
        }
        Resultado r = new Resultado(List.of(c("indicador", "Indicador", "enum"), cn("actual", "Periodo", "auto"), cn("anterior", "Periodo anterior", "auto"),
                cn("variacion", "Variación", "percent")), filas, null);
        r.notas.add("Periodo anterior: " + pf + " a " + pt + ".");
        return r;
    }

    private Map<String, Object> metricas(MapSqlParameterSource base, LocalDate f, LocalDate t) {
        MapSqlParameterSource p = new MapSqlParameterSource(base.getValues())
                .addValue("s", base.getValue("s"), Types.BIGINT)
                .addValue("f", f).addValue("t", t).addValue("ft", f.atStartOfDay()).addValue("tt", t.plusDays(1).atStartOfDay());
        return jdbc.queryForMap("WITH " + MF + ", " + ASI + """
                SELECT (SELECT COALESCE(SUM(monto), 0) FROM mf WHERE tipo = 'INGRESO') AS ingresos,
                       (SELECT COALESCE(SUM(monto), 0) FROM mf WHERE tipo = 'EGRESO') AS egresos,
                       (SELECT COALESCE(SUM(CASE WHEN tipo = 'INGRESO' THEN monto ELSE -monto END), 0) FROM mf) AS neto,
                       (SELECT COALESCE(SUM(v.total), 0) FROM ventas v WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                       ) AS ventas_total,
                       (SELECT COUNT(*) FROM ventas v WHERE v.estado = 'COMPLETADA' AND""" + VENTAS_RANGO + """
                       ) AS ventas_n,
                       (SELECT COALESCE(SUM(precio_final), 0) FROM membresias WHERE centro_id = :c AND estado <> 'CANCELADA'
                          AND created_at >= :ft AND created_at < :tt) AS membresias_importe,
                       (SELECT COUNT(*) FROM membresias WHERE centro_id = :c AND estado <> 'CANCELADA'
                          AND created_at >= :ft AND created_at < :tt) AS membresias_n,
                       (SELECT COUNT(*) FROM alumnos WHERE centro_id = :c AND deleted_at IS NULL AND fecha_ingreso BETWEEN :f AND :t) AS altas,
                       (SELECT COUNT(*) FROM asi) AS asistencias""", p);
    }

    // ------------------------------------------------------------------ utilidades

    private static final class Resultado {
        final List<Columna> columnas;
        final List<Map<String, Object>> filas;
        final Grafica grafica;
        final List<String> notas = new ArrayList<>();

        Resultado(List<Columna> columnas, List<Map<String, Object>> filas, Grafica grafica) {
            this.columnas = columnas;
            this.filas = filas;
            this.grafica = grafica;
        }
    }

    /** Columna que se suma en los totales si es dinero o conteo. */
    private static Columna c(String key, String label, String formato) {
        return new Columna(key, label, formato, "money".equals(formato) || "count".equals(formato));
    }

    /** Columna que NO se suma (promedios, capacidades, existencias...). */
    private static Columna cn(String key, String label, String formato) {
        return new Columna(key, label, formato, false);
    }

    private static BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal b) return b;
        return new BigDecimal(o.toString());
    }

    /** Fechas de JDBC a java.time (para que el JSON salga como "2026-12-03" y no en milisegundos). */
    private static Map<String, Object> normalizar(Map<String, Object> fila) {
        Map<String, Object> m = new LinkedHashMap<>();
        fila.forEach((k, v) -> {
            if (v instanceof java.sql.Timestamp ts) v = ts.toLocalDateTime();
            else if (v instanceof java.sql.Date d) v = d.toLocalDate();
            else if (v instanceof java.sql.Time tm) v = tm.toLocalTime().toString();
            m.put(k, v);
        });
        return m;
    }

    private static List<Total> totales(List<Columna> cols, List<Map<String, Object>> filas) {
        List<Total> out = new ArrayList<>();
        if (filas.isEmpty()) return out;
        for (Columna col : cols) {
            if (!col.total()) continue;
            BigDecimal suma = filas.stream().map(f -> f.get(col.key())).filter(v -> v instanceof Number)
                    .map(ReporteCatalogoService::dec).reduce(BigDecimal.ZERO, BigDecimal::add);
            out.add(new Total(col.key(), col.label(), suma, col.formato()));
        }
        return out;
    }

    /** limite > 0: solo los primeros N puntos (las filas ya vienen ordenadas de mayor a menor). */
    private static Grafica grafica(List<Map<String, Object>> filas, String labelKey, List<String> keys, List<String> series,
                                   String formato, String kind, int limite) {
        if (filas.isEmpty()) return null;
        List<Map<String, Object>> fuente = limite > 0 && filas.size() > limite ? filas.subList(0, limite) : filas;
        List<Map<String, Object>> puntos = fuente.stream().map(f -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            Object label = f.get(labelKey);
            pt.put("label", label instanceof java.sql.Date d ? d.toLocalDate().toString() : String.valueOf(label));
            pt.put("values", keys.stream().map(k -> f.get(k) == null ? 0 : f.get(k)).toList());
            return pt;
        }).toList();
        return new Grafica(kind, formato, series, puntos);
    }
}
