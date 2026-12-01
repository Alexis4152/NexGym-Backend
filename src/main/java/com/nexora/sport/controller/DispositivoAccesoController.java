package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.KioscoDtos.DispositivoDto;
import com.nexora.sport.dto.KioscoDtos.DispositivoRequest;
import com.nexora.sport.dto.KioscoDtos.EventoDto;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.DispositivoAccesoService;
import com.nexora.sport.service.KioscoService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Configuracion de los dispositivos de acceso y avisos de la entrada para recepcion. */
@RestController
@PreAuthorize("@sectionAccess.check('ASISTENCIA')")
public class DispositivoAccesoController {

    private final DispositivoAccesoService dispositivoService;
    private final KioscoService kioscoService;

    public DispositivoAccesoController(DispositivoAccesoService dispositivoService, KioscoService kioscoService) {
        this.dispositivoService = dispositivoService;
        this.kioscoService = kioscoService;
    }

    @GetMapping("/api/dispositivos-acceso")
    public ApiResponse<List<DispositivoDto>> listar(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(dispositivoService.listar(actor));
    }

    @PostMapping("/api/dispositivos-acceso")
    public ApiResponse<DispositivoDto> crear(@AuthenticationPrincipal Usuario actor, @Valid @RequestBody DispositivoRequest request) {
        return ApiResponse.ok("Dispositivo creado", dispositivoService.crear(actor, request));
    }

    @PutMapping("/api/dispositivos-acceso/{id}")
    public ApiResponse<DispositivoDto> actualizar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                  @Valid @RequestBody DispositivoRequest request) {
        return ApiResponse.ok("Dispositivo actualizado", dispositivoService.actualizar(actor, id, request));
    }

    @PostMapping("/api/dispositivos-acceso/{id}/codigo")
    public ApiResponse<DispositivoDto> regenerarCodigo(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok("Nuevo código generado", dispositivoService.regenerarCodigo(actor, id));
    }

    @DeleteMapping("/api/dispositivos-acceso/{id}")
    public ApiResponse<Void> revocar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        dispositivoService.revocar(actor, id);
        return ApiResponse.ok("Dispositivo dado de baja", null);
    }

    /** Avisos de hoy posteriores a `desdeId` (recepcion los consulta cada pocos segundos). */
    @GetMapping("/api/eventos-acceso")
    public ApiResponse<List<EventoDto>> eventos(@AuthenticationPrincipal Usuario actor,
                                                @RequestParam(defaultValue = "0") Long desdeId) {
        return ApiResponse.ok(kioscoService.eventos(actor, desdeId));
    }

    @PostMapping("/api/eventos-acceso/{id}/atender")
    public ApiResponse<EventoDto> atender(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(kioscoService.atender(actor, id));
    }
}
