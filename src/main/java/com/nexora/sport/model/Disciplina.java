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

    @Column(nullable = false)
    private boolean activo = true;

    // --- Columnas heredadas (ya no se usan): la disciplina es solo informativa; el tipo de acceso y
    // su horario viven en el plan (MembresiaPlan#tipoAcceso), y el cupo/instalacion en la clase.
    // Se conservan con un valor por defecto solo para satisfacer el NOT NULL del esquema existente
    // (ddl-auto=update no las elimina). No las expongas ni las uses en la logica.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ModalidadDisciplina modalidad = ModalidadDisciplina.CLASES;

    @Column(name = "requiere_instalacion", nullable = false)
    private boolean requiereInstalacion = false;
}
