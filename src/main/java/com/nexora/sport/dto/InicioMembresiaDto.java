package com.nexora.sport.dto;

import java.time.LocalDate;

/**
 * Como arrancaria la vigencia de una membresia dada de alta HOY (ver InicioMembresiaService):
 * se muestra en el formulario antes de confirmar, y es exactamente lo que aplica el backend.
 * Hay dos tipos de plan:
 *  - Plan POR CLASES con disciplina: la vigencia depende de que hoy quede una clase de su
 *    disciplina. hayClaseHoy=true -> arranca hoy SI registra asistencia hoy; si no, en fechaInicio
 *    (= siguiente dia habil). hayClaseHoy=false -> solo puede arrancar el siguiente dia habil.
 *  - Plan de ACCESO LIBRE o sin disciplina especifica (acceso completo): no depende de una clase.
 *    permiteInicioHoy=true -> el staff elige si arranca HOY o el proximo dia habil (fechaProximoHabil).
 *    Si hoy el centro no abre, permiteInicioHoy=false y solo queda el proximo dia habil.
 */
public record InicioMembresiaDto(
        boolean dependeDeClase,
        boolean hayClaseHoy,
        boolean permiteInicioHoy,
        LocalDate fechaInicio,
        LocalDate fechaProximoHabil,
        LocalDate fechaInicioAnticipable,
        String claseDisciplina,
        String claseSucursal,
        String claseHoraInicio,
        Long claseLugaresDisponibles,
        String mensaje
) {}
