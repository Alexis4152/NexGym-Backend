package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Ventana de mantenimiento programada por el SUPER_ADMIN (replica el modulo de DemoPV). Es de
 * la plataforma completa, no de un centro: el aviso sale en el Login de todos.
 *
 * No guarda un "estado": la fase (programada / en curso) y si ya termino se calculan siempre
 * comparando inicio/fin contra la hora actual (ver VentanaMantenimientoService), asi nunca se
 * desincroniza ni depende de un job. Las que ya terminaron se quedan como historial.
 */
@Entity
@Table(name = "ventanas_mantenimiento")
@Getter
@Setter
public class VentanaMantenimiento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "inicio", nullable = false)
    private LocalDateTime inicio;

    @Column(name = "fin", nullable = false)
    private LocalDateTime fin;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creada_por")
    private Usuario creadaPor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actualizada_por")
    private Usuario actualizadaPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
