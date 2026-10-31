package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Faltante de efectivo a cargo de una persona (homologado con DemoPV#Shortage): se genera
 * cuando un administrador resuelve una diferencia de entrega o de arqueo como "faltante
 * confirmado" y elige al responsable. Se cubre con pagos/abonos ({@link PagoFaltante}).
 */
@Entity
@Table(name = "faltantes")
@Getter
@Setter
public class Faltante {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    /** Responsable: quien lo debe cubrir. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "persona_id", nullable = false)
    private Usuario persona;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal abonado = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EstadoFaltante estado = EstadoFaltante.PENDIENTE;

    /** Corte del que salio: el que recibio la caja (ENTREGA) o el que se cerro (CIERRE). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corte_origen_id")
    private CorteCaja corteOrigen;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private OrigenFaltante origen = OrigenFaltante.ENTREGA;

    /** Nota del administrador al resolver la diferencia. */
    @Column(length = 200)
    private String motivo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creado_por", nullable = false)
    private Usuario creadoPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public BigDecimal getRestante() {
        return monto.subtract(abonado != null ? abonado : BigDecimal.ZERO);
    }
}
