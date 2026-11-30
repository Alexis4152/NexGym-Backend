package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** Dia festivo o en que el centro no abre (ver CalendarioCentroService). */
@Entity
@Table(name = "dias_inhabiles", uniqueConstraints = @UniqueConstraint(columnNames = {"centro_id", "fecha"}))
@Getter
@Setter
public class DiaInhabil {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(length = 120)
    private String descripcion;
}
