package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Dinero que el centro le debe a quien puso efectivo de su bolsa en una caja (un APORTE),
 * homologado con DemoPV#Reimbursement. Se paga completo: desde la caja de un corte abierto
 * (queda una salida REEMBOLSO) o por fuera (solo queda la constancia de quien, cuando y como).
 */
@Entity
@Table(name = "reembolsos")
@Getter
@Setter
public class Reembolso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "persona_id", nullable = false)
    private Usuario persona;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(length = 150)
    private String motivo;

    /** Corte en el que se hizo el aporte. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corte_origen_id")
    private CorteCaja corteOrigen;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EstadoReembolso estado = EstadoReembolso.PENDIENTE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "pagado_en")
    private LocalDateTime pagadoEn;

    /** Quien registro el pago en el sistema. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pago_registrado_por")
    private Usuario pagoRegistradoPor;

    @Enumerated(EnumType.STRING)
    @Column(name = "origen_pago", length = 10)
    private OrigenPagoReembolso origenPago;

    /** Corte de cuya caja salio el pago (solo origen CORTE). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corte_pago_id")
    private CorteCaja cortePago;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_externo", length = 20)
    private MetodoPagoExterno metodoExterno;

    /** Quien pago de su dinero (solo origen EXTERNO). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pagado_externo_por")
    private Usuario pagadoExternoPor;

    @Column(length = 100)
    private String referencia;

    @Column(name = "comprobante_url", length = 300)
    private String comprobanteUrl;
}
