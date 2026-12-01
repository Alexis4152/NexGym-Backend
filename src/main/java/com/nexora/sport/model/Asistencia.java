package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Registro rapido de asistencia. No requiere una {@link Reserva} previa porque
 * disciplinas de acceso libre (pesas, cardio) no manejan cupo por clase.
 *
 * Las anuladas no se borran (queda quien y por que), pero @SQLRestriction las saca de
 * TODA consulta JPQL/derivada: listados, conteos y reportes. Las consultas nativas sobre
 * la tabla deben filtrar "anulada = false" a mano.
 */
@Entity
@Table(name = "asistencias")
@SQLRestriction("anulada = false")
@Getter
@Setter
public class Asistencia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alumno_id", nullable = false)
    private Alumno alumno;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "disciplina_id")
    private Disciplina disciplina;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "clase_id")
    private Clase clase;

    /** La membresia con la que entro (y a la que se le desconto la clase, si es por clases).
     * Null en los registros anteriores a que se guardara. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "membresia_id")
    private Membresia membresia;

    /** La reserva con la que entro a la clase (quedo ASISTIO). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reserva_id")
    private Reserva reserva;

    /** true si esa reserva se creo al pasar lista ("solo por hoy"): al anular se cancela en vez de volver a RESERVADA. */
    @Column(name = "reserva_creada_al_registrar", nullable = false, columnDefinition = "boolean not null default false")
    private boolean reservaCreadaAlRegistrar = false;

    /** Horario fijo que se dio de alta al pasar lista ("siempre"): al anular se da de baja. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inscripcion_creada_id")
    private InscripcionClase inscripcionCreada;

    /** Esta asistencia arranco la vigencia de la membresia (era PENDIENTE comprada hoy). Anularla
     * no revierte el inicio: la membresia ya empezo a correr. */
    @Column(name = "arranco_membresia", nullable = false, columnDefinition = "boolean not null default false")
    private boolean arrancoMembresia = false;

    @Column(nullable = false)
    private LocalDate fecha = LocalDate.now();

    @Column(nullable = false)
    private LocalTime hora = LocalTime.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por")
    private Usuario registradoPor;

    /** Si la registro un dispositivo de acceso (kiosco) en vez de una persona. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dispositivo_id")
    private DispositivoAcceso dispositivo;

    @Column(nullable = false, columnDefinition = "boolean not null default false")
    private boolean anulada = false;

    @Column(name = "anulada_en")
    private LocalDateTime anuladaEn;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anulada_por")
    private Usuario anuladaPor;

    @Column(name = "anulada_motivo", length = 300)
    private String anuladaMotivo;
}
