package com.nexora.sport.controller;

import com.nexora.sport.dto.*;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.FaltanteService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** Faltantes de efectivo a cargo de una persona (solo administradores; lo valida el servicio). */
@RestController
@RequestMapping("/api/faltantes")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class FaltanteController {

    private final FaltanteService faltanteService;

    public FaltanteController(FaltanteService faltanteService) {
        this.faltanteService = faltanteService;
    }

    /** pagados=false (default): pendientes y con abonos; pagados=true: saldados. */
    @GetMapping
    public ApiResponse<PageResponse<FaltanteDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                         @RequestParam(defaultValue = "false") boolean pagados,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(faltanteService.listar(pagados, PageRequest.of(page, Math.min(size, 100)), actor));
    }

    @GetMapping("/total-pendiente")
    public ApiResponse<BigDecimal> totalPendiente(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(faltanteService.totalPendiente(actor));
    }

    @GetMapping("/{id}/pagos")
    public ApiResponse<List<PagoFaltanteDto>> pagos(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(faltanteService.pagos(id, actor));
    }

    @PostMapping("/{id}/pagos")
    public ApiResponse<FaltanteDto> pagar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                          @Valid @RequestBody PagoFaltanteRequest request) {
        return ApiResponse.ok("Pago registrado", faltanteService.pagar(id, request, actor));
    }
}
