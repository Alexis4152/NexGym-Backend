package com.nexora.sport.controller;

import com.nexora.sport.dto.*;
import com.nexora.sport.model.EstadoApartado;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.ApartadoPlanService;
import com.nexora.sport.service.ApartadoService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/apartados")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class ApartadoController {

    private final ApartadoService apartadoService;
    private final ApartadoPlanService apartadoPlanService;

    public ApartadoController(ApartadoService apartadoService, ApartadoPlanService apartadoPlanService) {
        this.apartadoService = apartadoService;
        this.apartadoPlanService = apartadoPlanService;
    }

    /** Pendientes de atender (productos + planes) para el badge del menu y el aviso de
     * "nuevo apartado" en la pantalla de Apartados. Mismo publico que la notificacion
     * (seccion TIENDA). */
    @GetMapping("/pendientes")
    public ApiResponse<Map<String, Long>> pendientes(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(Map.of(
                "productos", apartadoService.contarPendientes(actor),
                "planes", apartadoPlanService.contarPendientes(actor)));
    }

    @GetMapping
    public ApiResponse<PageResponse<ApartadoDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                           @RequestParam(required = false) String estado,
                                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                                           @RequestParam(required = false) String q,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        EstadoApartado filtro = (estado != null && !estado.isBlank()) ? EstadoApartado.valueOf(estado) : null;
        return ApiResponse.ok(apartadoService.listar(actor, filtro, desde, hasta, q, PageRequest.of(page, size)));
    }

    @GetMapping("/{id}")
    public ApiResponse<ApartadoDto> obtener(@PathVariable Long id, @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(apartadoService.obtener(id, actor));
    }

    @PostMapping("/{id}/confirmar")
    public ApiResponse<ApartadoDto> confirmar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                               @Valid @RequestBody ApartadoConfirmRequest request) {
        return ApiResponse.ok("Apartado confirmado", apartadoService.confirmar(id, actor, request));
    }

    @PostMapping("/{id}/completar")
    public ApiResponse<ApartadoDto> completar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                               @Valid @RequestBody ApartadoCompleteRequest request) {
        return ApiResponse.ok("Apartado completado", apartadoService.completar(id, actor, request));
    }

    @PostMapping("/{id}/cancelar")
    public ApiResponse<ApartadoDto> cancelar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                              @Valid @RequestBody ApartadoCancelRequest request) {
        return ApiResponse.ok("Apartado cancelado", apartadoService.cancelar(id, actor, request));
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public ApiResponse<ApartadoDto> eliminarItem(@PathVariable Long id, @PathVariable Long itemId, @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Articulo quitado del apartado", apartadoService.eliminarItem(id, itemId, actor));
    }
}
