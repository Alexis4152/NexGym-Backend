package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/**
 * Instalacion o espacio fisico dentro de una Sucursal (ej. "Alberca A", "Ring de box").
 * Puede estar limitada a ciertas disciplinas (ver {@link #disciplinas}).
 */
@Entity
@Table(name = "lugares")
@Getter
@Setter
public class Lugar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id", nullable = false)
    private Sucursal sucursal;

    @Column(nullable = false, length = 150)
    private String nombre;

    /** Direccion propia; solo si usaDireccionSucursal = false (otro edificio, otra calle). */
    @Column(length = 300)
    private String direccion;

    /** La instalacion esta en el mismo domicilio de su sucursal (lo mas comun). */
    @Column(name = "usa_direccion_sucursal", nullable = false, columnDefinition = "boolean default true")
    private boolean usaDireccionSucursal = true;

    /** Indicacion extra para llegar: "Planta alta", "Piso 3, al fondo"... */
    @Column(length = 150)
    private String indicacion;

    /** Donde esta, para mostrarlo: el domicilio (el de la sucursal o el propio) y la indicacion. */
    public String ubicacion() {
        String base = usaDireccionSucursal ? (sucursal != null ? sucursal.getDireccion() : null) : direccion;
        String extra = indicacion != null && !indicacion.isBlank() ? indicacion.trim() : null;
        if (base == null || base.isBlank()) return extra;
        return extra != null ? base.trim() + " · " + extra : base.trim();
    }

    @Column(length = 300)
    private String notas;

    @Column(name = "capacidad_maxima")
    private Integer capacidadMaxima;

    @Column(nullable = false)
    private boolean activo = true;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "lugar_disciplinas",
            joinColumns = @JoinColumn(name = "lugar_id"),
            inverseJoinColumns = @JoinColumn(name = "disciplina_id")
    )
    private Set<Disciplina> disciplinas = new HashSet<>();
}
