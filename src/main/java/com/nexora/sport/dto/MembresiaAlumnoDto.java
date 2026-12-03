package com.nexora.sport.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Renglon del listado de membresias: UNO por alumno. Cada renovacion sigue siendo su propia
 * membresia (su historial), pero en el listado solo se ve la actual.
 *
 * @param actual         la vigente; si no tiene, la ultima que tuvo
 * @param otrasVigentes  otros planes vigentes o su renovacion por iniciar
 * @param saldoPendiente lo que debe entre todas sus membresias (sin las canceladas)
 */
public record MembresiaAlumnoDto(Long alumnoId, String alumnoNombre, MembresiaDto actual,
                                 List<MembresiaDto> otrasVigentes, BigDecimal saldoPendiente) {}
