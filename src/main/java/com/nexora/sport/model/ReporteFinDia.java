package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Reporte de fin de dia de una caja (homologado con DemoPV#CashDayReport): el correo con el Excel
 * de los cortes del dia. Se guarda ANTES de enviarlo para que un fallo del correo no lo pierda:
 * si no sale, se reintenta cada 5 minutos hasta las 8:00 a. m. siguientes (minimo 3 horas) y siempre se puede
 * descargar o reenviar desde el historial de cortes. Sus cortes apuntan a el
 * ({@link CorteCaja#getReporteFinDia()}). Ver ReporteFinDiaService.
 */
@Entity
@Table(name = "reportes_fin_dia", indexes = @Index(name = "ix_reportes_fin_dia_estado", columnList = "estado"))
@Getter
@Setter
public class ReporteFinDia {

    /** Que lo genero: el boton "Corte de fin de dia", el cierre automatico del centro o un reenvio del historial. */
    public enum Disparo { MANUAL, PROGRAMADO, REENVIO }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "caja_registradora_id")
    private CajaRegistradora cajaRegistradora;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Disparo disparo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private EstadoReporteFinDia estado = EstadoReporteFinDia.PENDIENTE;

    @Column(nullable = false)
    private int intentos = 0;

    @Column(name = "ultimo_intento_en")
    private LocalDateTime ultimoIntentoEn;

    /** Hasta cuando se reintenta solo (las 8:00 a. m. siguientes a crearlo, minimo 3 horas). */
    @Column(name = "reintentar_hasta")
    private LocalDateTime reintentarHasta;

    @Column(name = "enviado_en")
    private LocalDateTime enviadoEn;

    /** Ultimo reenvio manual exitoso desde el historial (el historial lo muestra como "Reenviado"). */
    @Column(name = "reenviado_en")
    private LocalDateTime reenviadoEn;

    /** Correos a los que ya les llego, separados por coma: al reintentar se omiten. */
    @Column(name = "enviado_a", columnDefinition = "TEXT")
    private String enviadoA;

    @Column(name = "ultimo_error", length = 1000)
    private String ultimoError;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
