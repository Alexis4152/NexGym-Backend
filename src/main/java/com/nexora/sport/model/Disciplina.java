package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * Disciplina configurable (box, crossfit, pesas...). A proposito NO es un enum:
 * el administrador debe poder crear disciplinas nuevas sin tocar codigo.
 */
@Entity
@Table(name = "disciplinas")
@Getter
@Setter
public class Disciplina {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @Column(nullable = false, length = 100)
    private String nombre;

    @Column(length = 500)
    private String descripcion;

    @Column(length = 10)
    private String icono;

    @Column(length = 9)
    private String color;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ModalidadDisciplina modalidad = ModalidadDisciplina.CLASES;

    @Column(name = "limite_alumnos")
    private Integer limiteAlumnos;

    @Column(name = "requiere_instalacion", nullable = false)
    private boolean requiereInstalacion = true;

    @Column(nullable = false)
    private boolean activo = true;

    /** Acceso libre (ACCESO_LIBRE o MIXTA): abierto las 24 horas, o de apertura a cierre. */
    @Column(name = "acceso_libre_24h", nullable = false, columnDefinition = "boolean default true")
    private boolean accesoLibre24h = true;

    /** Si cierre es antes que apertura el horario cruza la medianoche (p. ej. 18:00 a 02:00). */
    @Column(name = "acceso_libre_apertura")
    private java.time.LocalTime accesoLibreApertura;

    @Column(name = "acceso_libre_cierre")
    private java.time.LocalTime accesoLibreCierre;

    public boolean permiteAccesoLibre() {
        return modalidad != ModalidadDisciplina.CLASES;
    }

    public boolean permiteClases() {
        return modalidad != ModalidadDisciplina.ACCESO_LIBRE;
    }

    /** Si a esa hora se puede entrar con acceso libre. */
    public boolean accesoLibreAbiertoA(java.time.LocalTime hora) {
        if (accesoLibre24h || accesoLibreApertura == null || accesoLibreCierre == null) return true;
        if (accesoLibreCierre.isAfter(accesoLibreApertura)) {
            return !hora.isBefore(accesoLibreApertura) && hora.isBefore(accesoLibreCierre);
        }
        return !hora.isBefore(accesoLibreApertura) || hora.isBefore(accesoLibreCierre); // cruza la medianoche
    }

    /** "24 horas" o "06:00 a 22:00". */
    public String horarioAccesoLibre() {
        if (accesoLibre24h || accesoLibreApertura == null || accesoLibreCierre == null) return "24 horas";
        return accesoLibreApertura + " a " + accesoLibreCierre;
    }
}
