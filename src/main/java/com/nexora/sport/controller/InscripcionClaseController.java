package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.AusenciaHorarioFijoDto;
import com.nexora.sport.dto.AvisoAusenciaRequest;
import com.nexora.sport.dto.ClaseInscribibleDto;
import com.nexora.sport.dto.InscripcionClaseDto;
import com.nexora.sport.dto.InscripcionClaseRequest;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.InscripcionClaseService;
import com.nexora.sport.service.MisClasesService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Horarios fijos del alumno (se administran desde su expediente). */
@RestController
@RequestMapping("/api/inscripciones-clase")
@PreAuthorize("@sectionAccess.check('ALUMNOS')")
public class InscripcionClaseController {

    private final InscripcionClaseService inscripcionService;
    private final MisClasesService misClasesService;

    public InscripcionClaseController(InscripcionClaseService inscripcionService, MisClasesService misClasesService) {
        this.inscripcionService = inscripcionService;
        this.misClasesService = misClasesService;
    }

    @GetMapping
    public ApiResponse<List<InscripcionClaseDto>> listar(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId) {
        return ApiResponse.ok(inscripcionService.listarPorAlumno(actor, alumnoId));
    }

    @GetMapping("/clases-disponibles")
    public ApiResponse<List<ClaseInscribibleDto>> clasesDisponibles(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId) {
        return ApiResponse.ok(inscripcionService.clasesParaInscribir(actor, alumnoId));
    }

    @PostMapping
    @PreAuthorize("@sectionAccess.check('ALUMNOS') and @permisoAccess.check('ALUMNOS_EDITAR')")
    public ApiResponse<InscripcionClaseDto> crear(@AuthenticationPrincipal Usuario actor, @Valid @RequestBody InscripcionClaseRequest request) {
        return ApiResponse.ok("Horario fijo registrado", inscripcionService.crear(actor, request.alumnoId(), request.claseId()));
    }

    /** Enlace personal "Mis clases" del alumno, para mandarselo (correo/WhatsApp). */
    @GetMapping("/enlace-mis-clases")
    public ApiResponse<String> enlaceMisClases(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId) {
        return ApiResponse.ok(misClasesService.enlaceDe(actor, alumnoId));
    }

    @PostMapping("/enlace-mis-clases/regenerar")
    @PreAuthorize("@sectionAccess.check('ALUMNOS') and @permisoAccess.check('ALUMNOS_EDITAR')")
    public ApiResponse<String> regenerarEnlaceMisClases(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId) {
        return ApiResponse.ok("Enlace regenerado: el anterior ya no sirve", misClasesService.regenerar(actor, alumnoId));
    }

    @GetMapping("/ausencias")
    public ApiResponse<List<AusenciaHorarioFijoDto>> ausencias(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId) {
        return ApiResponse.ok(inscripcionService.listarAusencias(actor, alumnoId));
    }

    /** El alumno avisa que no ira ese dia: su lugar queda libre para otros. */
    @PostMapping("/{id}/ausencias")
    @PreAuthorize("@sectionAccess.check('ALUMNOS') and @permisoAccess.check('ALUMNOS_EDITAR')")
    public ApiResponse<AusenciaHorarioFijoDto> avisarAusencia(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                              @Valid @RequestBody AvisoAusenciaRequest request) {
        return ApiResponse.ok("Aviso registrado: su lugar de ese día queda libre",
                inscripcionService.avisarAusencia(actor, id, request.fecha(), request.motivo()));
    }

    @DeleteMapping("/ausencias/{ausenciaId}")
    @PreAuthorize("@sectionAccess.check('ALUMNOS') and @permisoAccess.check('ALUMNOS_EDITAR')")
    public ApiResponse<Void> quitarAviso(@AuthenticationPrincipal Usuario actor, @PathVariable Long ausenciaId) {
        inscripcionService.quitarAviso(actor, ausenciaId);
        return ApiResponse.ok("Aviso quitado: vuelve a tener su lugar ese día", null);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@sectionAccess.check('ALUMNOS') and @permisoAccess.check('ALUMNOS_EDITAR')")
    public ApiResponse<Void> cancelar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        inscripcionService.cancelar(actor, id);
        return ApiResponse.ok("Horario dado de baja", null);
    }
}
