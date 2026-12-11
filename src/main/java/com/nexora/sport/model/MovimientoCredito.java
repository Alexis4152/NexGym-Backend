package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Un renglon de la cuenta de credito (fiado) de un alumno:
 *  - CARGO: una venta del POS a credito (su total) o una membresia renovada a credito (lo que no pago).
 *  - ABONO: un pago a cuenta, al vender (lo que deja en ese momento) o despues desde "Creditos".
 *  - INTERES: de una compra a credito o por deuda (ver InteresCredito).
 *
 * Saldo del alumno = cargos + intereses - abonos, sin contar los cancelados. Un abono entra al corte de
 * caja de quien lo cobra (por metodo) y genera su ingreso en el libro de Caja.
 */
@Entity
@Table(name = "creditos_movimientos", indexes = {
        @Index(name = "ix_creditos_mov_alumno", columnList = "alumno_id"),
        @Index(name = "ix_creditos_mov_corte", columnList = "corte_caja_id")
})
@Getter
@Setter
public class MovimientoCredito {


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alumno_id", nullable = false)
    private Alumno alumno;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TipoMovimientoCredito tipo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    /** CARGO: la venta a credito. ABONO: la venta en la que se dejo (null si fue despues). */
    @Column(name = "venta_id")
    private Long ventaId;

    /** CARGO o INTERES de una membresia renovada a credito: su pago (PagoMembresia con metodo CREDITO). */
    @Column(name = "pago_membresia_id")
    private Long pagoMembresiaId;

    /** ABONO: como pago (EFECTIVO, TARJETA o TRANSFERENCIA). */
    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_pago", length = 20)
    private MetodoPago metodoPago;

    @Column(name = "monto_recibido", precision = 12, scale = 2)
    private BigDecimal montoRecibido;

    @Column(precision = 12, scale = 2)
    private BigDecimal cambio;

    /** ABONO: corte de caja de quien lo cobro (obligatorio en efectivo). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corte_caja_id")
    private CorteCaja corteCaja;

    /** ABONO: su ingreso en el libro de Caja. */
    @Column(name = "movimiento_financiero_id")
    private Long movimientoFinancieroId;

    /**
     * Regimen de credito a plazo (Centro#creditoPlazosActivo). Solo en CARGO gobernados por plazo;
     * null = cargo normal (fiado clasico, sin plazo). Producto: viernes en que se debe liquidar
     * (el mismo viernes si se compro en viernes). Membresia: createdAt + plazoMeses.
     */
    @Column(name = "vence_el")
    private java.time.LocalDate venceEl;

    /** Solo CARGO de membresia a plazo: createdAt + plazoMaxMeses (tope; al pasarlo se bloquea el credito). */
    @Column(name = "limite_el")
    private java.time.LocalDate limiteEl;

    /** Mora semanal del credito a plazo: filas tipo=INTERES con pagoMembresiaId, una por semana vencida. */
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean mora = false;

    @Column(length = 300)
    private String nota;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por") // null = el sistema (interes por deuda)
    private Usuario registradoPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    private boolean cancelado = false;

    @Column(name = "cancelado_en")
    private LocalDateTime canceladoEn;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelado_por")
    private Usuario canceladoPor;

    @Column(name = "motivo_cancelacion", length = 300)
    private String motivoCancelacion;
}
