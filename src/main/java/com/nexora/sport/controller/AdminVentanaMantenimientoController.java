package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.VentanaMantenimientoDtos;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.VentanaMantenimientoService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Administracion de las ventanas de mantenimiento: infraestructura de toda la plataforma (el
 * aviso sale en el Login de todos los centros), solo SUPER_ADMIN. Lo que lee el Login sin
 * sesion vive en PublicMantenimientoController.
 */
@RestController
@RequestMapping("/api/admin/mantenimiento")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminVentanaMantenimientoController {

    private final VentanaMantenimientoService service;

    public AdminVentanaMantenimientoController(VentanaMantenimientoService service) {
        this.service = service;
    }

    @GetMapping("/actual")
    public ApiResponse<VentanaMantenimientoDtos.Vista> actual() {
        return ApiResponse.ok(service.actual().orElse(null));
    }

    @PostMapping
    public ApiResponse<VentanaMantenimientoDtos.Vista> programar(@Valid @RequestBody VentanaMantenimientoDtos.CrearRequest request,
                                                                 @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Ventana de mantenimiento programada", service.programar(request, actor));
    }

    @PutMapping("/{id}/extender")
    public ApiResponse<VentanaMantenimientoDtos.Vista> extender(@PathVariable Long id,
                                                                @Valid @RequestBody VentanaMantenimientoDtos.ExtenderRequest request,
                                                                @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Ventana de mantenimiento prolongada", service.extender(id, request, actor));
    }

    /** Termina ya una ventana en curso (el fin pasa a ser este momento). */
    @PutMapping("/{id}/terminar")
    public ApiResponse<VentanaMantenimientoDtos.Vista> terminar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Mantenimiento terminado", service.terminarAhora(id, actor));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> cancelar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor) {
        service.cancelar(id, actor);
        return ApiResponse.ok("Ventana de mantenimiento cancelada", null);
    }
}
