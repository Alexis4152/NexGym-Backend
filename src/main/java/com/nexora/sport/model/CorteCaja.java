package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Turno de un cajero sobre una {@link CajaRegistradora} (homologado con DemoPV#CashCut). Al
 * abrir RECIBE la caja: cuenta lo que dejo el turno anterior (montoInicial) contra lo que debia
 * recibir (montoInicialEsperado) -> estadoEntrega. Mientras esta abierto acumula ventas, pagos
 * de membresia y movimientos de efectivo. Al cerrar hace ARQUEO: lo contado (montoContado)
 * contra el esperado (montoFinal) -> estadoArqueo; lo contado queda en la caja para el
 * siguiente turno (montoEntregado).
 *
 * Un corte abierto por cajero y uno por caja. Dueno/Administrador pueden abrir mas de uno el
 * mismo dia; el resto del personal solo uno por dia.
 *
 * Las columnas agregadas con las cajas son nullable a proposito (ddl-auto=update no puede
 * agregar NOT NULL a una tabla con datos): null = corte anterior a las cajas / no aplica.
 */
@Entity
@Table(name = "cortes_caja")
@Getter
@Setter
public class CorteCaja {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cerrado_por")
    private Usuario cerradoPor;

    @Column(name = "monto_inicial", nullable = false, precision = 12, scale = 2)
    private BigDecimal montoInicial = BigDecimal.ZERO;

    @Column(name = "monto_final", precision = 12, scale = 2)
    private BigDecimal montoFinal;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal gastos = BigDecimal.ZERO;

    @Column(name = "total_ventas", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalVentas = BigDecimal.ZERO;

    @Column(name = "ventas_efectivo", nullable = false, precision = 12, scale = 2)
    private BigDecimal ventasEfectivo = BigDecimal.ZERO;

    @Column(name = "ventas_tarjeta", nullable = false, precision = 12, scale = 2)
    private BigDecimal ventasTarjeta = BigDecimal.ZERO;

    @Column(name = "ventas_transferencia", nullable = false, precision = 12, scale = 2)
    private BigDecimal ventasTransferencia = BigDecimal.ZERO;

    @Column(name = "ventas_otro", nullable = false, precision = 12, scale = 2)
    private BigDecimal ventasOtro = BigDecimal.ZERO;

    @Column(name = "total_transacciones", nullable = false)
    private int totalTransacciones = 0;

    @Column(name = "canceladas", nullable = false)
    private int canceladas = 0;

    @Column(name = "total_cancelado", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCancelado = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EstadoCorteCaja estado = EstadoCorteCaja.ABIERTO;

    @Column(length = 300)
    private String notas;

    @Column(name = "abierto_en", nullable = false, updatable = false)
    private LocalDateTime abiertoEn = LocalDateTime.now();

    @Column(name = "cerrado_en")
    private LocalDateTime cerradoEn;

    // ---------------------------------------------------------------- caja y entrega
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "caja_registradora_id")
    private CajaRegistradora cajaRegistradora;

    /** Reporte de fin de dia en el que se mando este corte (null: todavia no, o anterior a que se guardaran). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reporte_fin_dia_id")
    private ReporteFinDia reporteFinDia;

    /** Corte anterior de la misma caja (de quien se recibio). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corte_anterior_id")
    private CorteCaja corteAnterior;

    /** Lo que DEBIA recibir al abrir (entrega pendiente de la caja); null = sin entrega previa. */
    @Column(name = "monto_inicial_esperado", precision = 12, scale = 2)
    private BigDecimal montoInicialEsperado;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_conteo_recibido", length = 20)
    private MetodoConteo metodoConteoRecibido;

    @Column(name = "nota_recepcion", length = 500)
    private String notaRecepcion;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_entrega", length = 12)
    private EstadoDiferencia estadoEntrega;

    @Column(name = "diferencia_entrega", precision = 12, scale = 2)
    private BigDecimal diferenciaEntrega;

    /** Como se resolvio la diferencia de entrega (estadoEntrega=RESUELTA). */
    @Enumerated(EnumType.STRING)
    @Column(name = "resolucion_entrega", length = 25)
    private ResolucionEntrega resolucionEntrega;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entrega_resuelta_por")
    private Usuario entregaResueltaPor;

    @Column(name = "entrega_resuelta_en")
    private LocalDateTime entregaResueltaEn;

    @Column(name = "nota_resolucion_entrega", length = 200)
    private String notaResolucionEntrega;

    // ---------------------------------------------------------------- totales del turno
    /** Pagos de membresia cobrados en el turno, por metodo (el efectivo cuenta en el arqueo). */
    @Column(name = "membresias_efectivo", precision = 12, scale = 2)
    private BigDecimal membresiasEfectivo;

    @Column(name = "membresias_tarjeta", precision = 12, scale = 2)
    private BigDecimal membresiasTarjeta;

    @Column(name = "membresias_transferencia", precision = 12, scale = 2)
    private BigDecimal membresiasTransferencia;

    @Column(name = "membresias_otro", precision = 12, scale = 2)
    private BigDecimal membresiasOtro;

    @Column(name = "pagos_membresia")
    private Integer pagosMembresia;

    @Column(name = "total_entradas", precision = 12, scale = 2)
    private BigDecimal totalEntradas;

    @Column(name = "total_retiros", precision = 12, scale = 2)
    private BigDecimal totalRetiros;

    @Column(name = "total_reembolsos", precision = 12, scale = 2)
    private BigDecimal totalReembolsos;

    @Column(name = "total_prestamos_salida", precision = 12, scale = 2)
    private BigDecimal totalPrestamosSalida;

    /** Si el corte ya estaba cerrado en ese momento (p. ej. al cancelar uno de sus cobros). */
    public static boolean cerradoAntesDe(CorteCaja corte, java.time.LocalDateTime momento) {
        return corte != null && corte.getCerradoEn() != null && momento != null && !corte.getCerradoEn().isAfter(momento);
    }

    /** Efectivo devuelto en este corte al cancelar ventas o pagos de turnos ya cerrados. */
    @Column(name = "total_devoluciones", precision = 12, scale = 2)
    private BigDecimal totalDevoluciones;

    /** Ventas a credito y abonos de credito cobrados en el turno (ver CalculadoraCorte). */
    @Column(name = "ventas_credito", precision = 12, scale = 2)
    private BigDecimal ventasCredito;

    @Column(name = "abonos_credito_efectivo", precision = 12, scale = 2)
    private BigDecimal abonosCreditoEfectivo;

    @Column(name = "abonos_credito_tarjeta", precision = 12, scale = 2)
    private BigDecimal abonosCreditoTarjeta;

    @Column(name = "abonos_credito_transferencia", precision = 12, scale = 2)
    private BigDecimal abonosCreditoTransferencia;

    // ---------------------------------------------------------------- arqueo de cierre
    /** Efectivo contado al cerrar; null = nadie conto (cierre forzado sin conteo / automatico). */
    @Column(name = "monto_contado", precision = 12, scale = 2)
    private BigDecimal montoContado;

    /** montoContado - montoFinal (esperado). */
    @Column(name = "diferencia_efectivo", precision = 12, scale = 2)
    private BigDecimal diferenciaEfectivo;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_conteo", length = 20)
    private MetodoConteo metodoConteo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contado_por")
    private Usuario contadoPor;

    @Column(name = "evidencia_conteo_url", length = 300)
    private String evidenciaConteoUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_arqueo", length = 12)
    private EstadoDiferencia estadoArqueo;

    /** Lo que se deja en la caja para el siguiente turno (lo contado, o el esperado si nadie conto). */
    @Column(name = "monto_entregado", precision = 12, scale = 2)
    private BigDecimal montoEntregado;

    /** Como se resolvio la diferencia del arqueo (estadoArqueo=RESUELTA). */
    @Enumerated(EnumType.STRING)
    @Column(name = "resolucion_arqueo", length = 15)
    private ResolucionArqueo resolucionArqueo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arqueo_resuelto_por")
    private Usuario arqueoResueltoPor;

    @Column(name = "arqueo_resuelto_en")
    private LocalDateTime arqueoResueltoEn;

    @Column(name = "nota_resolucion_arqueo", length = 200)
    private String notaResolucionArqueo;

    /**
     * Diferencia del arqueo tomando en cuenta la recepcion (igual que DemoPV#getEffectiveCashDifference).
     * El esperado al cerrar parte del fondo contado al recibir; si esa diferencia se resolvio como
     * error de conteo con el corte ya cerrado (su fondo no se pudo corregir), el esperado quedo
     * desfasado justo por esa diferencia y aqui se descuenta. Ej.: debia recibir $100 y conto
     * $1,000 (+$900, error de conteo); al cerrar esperaba $1,000 y conto $800 (-$200): la
     * diferencia real del turno es +$700.
     */
    public BigDecimal getDiferenciaEfectivaArqueo() {
        if (diferenciaEfectivo == null) return null;
        boolean errorAlRecibir = resolucionEntrega == ResolucionEntrega.ERROR_CONTEO
                && diferenciaEntrega != null && montoInicialEsperado != null && montoInicial != null
                && montoInicial.compareTo(montoInicialEsperado) != 0;
        return errorAlRecibir ? diferenciaEfectivo.add(diferenciaEntrega) : diferenciaEfectivo;
    }

    /**
     * true si este corte ya entro en un corte de fin de dia, asi que tiene reporte que descargar
     * o reenviar: ligado a uno, o (cortes de antes de que se guardaran los reportes) cerrado
     * antes del ultimo fin de dia de su caja.
     */
    public boolean isReporteFinDiaDisponible() {
        if (reporteFinDia != null) return true;
        if (estado != EstadoCorteCaja.CERRADO || cerradoEn == null || cajaRegistradora == null) return false;
        LocalDateTime ultimoFinDia = cajaRegistradora.getUltimoFinDiaEn();
        return ultimoFinDia != null && !cerradoEn.isAfter(ultimoFinDia);
    }
}
