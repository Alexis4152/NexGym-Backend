package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Cada escaneo en un dispositivo de acceso. Recepcion los ve en vivo (aviso de que alguien
 * entro) y atiende los que lo requieren: rechazos y entradas fuera de su horario.
 */
@Entity
@Table(name = "eventos_acceso", indexes = @Index(name = "idx_evento_acceso_centro_id", columnList = "centro_id, id"))
@Getter
@Setter
public class EventoAcceso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id", nullable = false)
    private Sucursal sucursal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dispositivo_id", nullable = false)
    private DispositivoAcceso dispositivo;

    /** Null si el QR no corresponde a ningun alumno del centro. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alumno_id")
    private Alumno alumno;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "asistencia_id")
    private Asistencia asistencia;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private ResultadoAcceso resultado;

    /** Lo que vio el alumno en la pantalla. */
    @Column(name = "mensaje_alumno", nullable = false, length = 200)
    private String mensajeAlumno;

    /** El detalle para el personal (con nombre completo, montos, etc.). */
    @Column(name = "detalle_personal", nullable = false, length = 400)
    private String detallePersonal;

    @Column(name = "fecha_hora", nullable = false)
    private LocalDateTime fechaHora = LocalDateTime.now();

    @Column(name = "requiere_atencion", nullable = false)
    private boolean requiereAtencion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "atendido_por")
    private Usuario atendidoPor;

    @Column(name = "atendido_en")
    private LocalDateTime atendidoEn;
}
