package com.nexora.sport.controller;

import com.nexora.sport.dto.AnularAsistenciaRequest;
import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.AsistenciaDto;
import com.nexora.sport.dto.AsistenciaRequest;
import com.nexora.sport.dto.ClaseHoyDto;
import com.nexora.sport.dto.ListaClaseDto;
import com.nexora.sport.dto.OpcionesAsistenciaDto;

import java.time.LocalDate;
import java.util.List;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.AsistenciaService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/asistencias")
@PreAuthorize("@sectionAccess.check('ASISTENCIA')")
public class AsistenciaController {

    private final AsistenciaService asistenciaService;

    public AsistenciaController(AsistenciaService asistenciaService) {
        this.asistenciaService = asistenciaService;
    }

    @GetMapping
    public ApiResponse<PageResponse<AsistenciaDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                             @RequestParam(required = false) String q,
                                                             @RequestParam(required = false) Long disciplinaId,
                                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                                             @RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(asistenciaService.listar(actor, q, disciplinaId, desde, hasta, PageRequest.of(page, size)));
    }

    /** A que puede entrar el alumno ahora (clases en horario y acceso libre), con la membresia recomendada. */
    @GetMapping("/opciones")
    @PreAuthorize("@sectionAccess.check('ASISTENCIA') and @permisoAccess.check('ASISTENCIAS_REGISTRAR')")
    public ApiResponse<OpcionesAsistenciaDto> opciones(@AuthenticationPrincipal Usuario actor, @RequestParam Long alumnoId,
                                                       @RequestParam(required = false) Long claseId) {
        return ApiResponse.ok(asistenciaService.opciones(actor, alumnoId, claseId));
    }

    /** "Pasar lista por clase": las clases de hoy en el alcance del usuario (un entrenador ve las suyas). */
    @GetMapping("/clases-hoy")
    public ApiResponse<List<ClaseHoyDto>> clasesHoy(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(asistenciaService.clasesHoy(actor));
    }

    @GetMapping("/clases-hoy/{claseId}/lista")
    public ApiResponse<ListaClaseDto> listaClase(@AuthenticationPrincipal Usuario actor, @PathVariable Long claseId) {
        return ApiResponse.ok(asistenciaService.listaClase(actor, claseId));
    }

    /** Ver la seccion no basta: registrar requiere el permiso (el Entrenador no lo trae por defecto). */
    @PostMapping
    @PreAuthorize("@sectionAccess.check('ASISTENCIA') and @permisoAccess.check('ASISTENCIAS_REGISTRAR')")
    public ApiResponse<AsistenciaDto> registrar(@AuthenticationPrincipal Usuario actor, @Valid @RequestBody AsistenciaRequest request) {
        return ApiResponse.ok("Asistencia registrada", asistenciaService.registrar(actor, request));
    }

    /** Solo las de hoy; devuelve la clase a la membresia y libera la reserva/horario creado al registrarla. */
    @PostMapping("/{id}/anular")
    @PreAuthorize("@sectionAccess.check('ASISTENCIA') and @permisoAccess.check('ASISTENCIAS_REGISTRAR')")
    public ApiResponse<Void> anular(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                    @Valid @RequestBody AnularAsistenciaRequest request) {
        String aviso = asistenciaService.anular(actor, id, request.motivo());
        return ApiResponse.ok(aviso != null ? "Asistencia anulada. " + aviso : "Asistencia anulada", null);
    }
}
