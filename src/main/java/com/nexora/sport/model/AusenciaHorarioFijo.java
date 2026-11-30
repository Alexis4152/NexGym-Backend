package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Una fecha en que el alumno no ocupo su horario fijo:
 * <ul>
 *   <li>AVISO: aviso con anticipacion que no iria. Su lugar de ESA fecha queda libre para otros
 *       (ver InscripcionClaseRepository#countOcupando).</li>
 *   <li>FALTA: no aviso y no paso lista (lo registra FaltasHorarioFijoJob al dia siguiente).</li>
 * </ul>
 */
@Entity
@Table(name = "ausencias_horario_fijo", uniqueConstraints = @UniqueConstraint(columnNames = {"inscripcion_id", "fecha"}))
@Getter
@Setter
public class AusenciaHorarioFijo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inscripcion_id", nullable = false)
    private InscripcionClase inscripcion;

    @Column(nullable = false)
    private LocalDate fecha;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TipoAusenciaHorario tipo;

    @Column(length = 300)
    private String motivo;

    /** Null en las faltas (las registra el sistema). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por")
    private Usuario registradoPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
