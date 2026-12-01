package com.nexora.sport.model;

/**
 * Como se usa una disciplina:
 *  - CLASES: solo en sus clases (box, spinning...).
 *  - ACCESO_LIBRE: entra cuando quiera dentro de su horario de acceso (gym, cardio); no lleva clases.
 *  - MIXTA: las dos; cada plan decide si da acceso libre o es por clases (MembresiaPlan#requiereClase).
 */
public enum ModalidadDisciplina {
    CLASES,
    ACCESO_LIBRE,
    MIXTA
}
