package com.nexora.sport.model;

/**
 * Como da acceso un {@link MembresiaPlan} (lo que antes vivia en la disciplina como modalidad):
 *  - POR_CLASES: solo deja entrar a sus clases (box, spinning...).
 *  - ACCESO_LIBRE: entra cuando quiera dentro del horario de acceso libre del plan (gym, cardio); sin clases.
 *  - AMBAS: las dos, acceso libre y clases.
 * La disciplina es solo informativa; el tipo de acceso lo decide el plan.
 */
public enum TipoAccesoPlan {
    POR_CLASES,
    ACCESO_LIBRE,
    AMBAS
}
