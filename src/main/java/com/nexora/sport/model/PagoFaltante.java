package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Pago o abono a un {@link Faltante} (homologado con DemoPV#ShortagePayment). Si el efectivo
 * entro a una caja, movimientoEfectivo apunta a la entrada PAGO_FALTANTE de ese corte.
 */
@Entity
@Table(name = "pagos_faltante")
@Getter
@Setter
public class PagoFaltante {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "faltante_id", nullable = false)
    private Faltante faltante;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MetodoPagoFaltante metodo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "movimiento_efectivo_id")
    private MovimientoEfectivo movimientoEfectivo;

    @Column(length = 100)
    private String referencia;

    @Column(name = "comprobante_url", length = 300)
    private String comprobanteUrl;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por", nullable = false)
    private Usuario registradoPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
