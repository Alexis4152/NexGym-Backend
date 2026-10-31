package com.nexora.sport.controller;

import com.nexora.sport.dto.*;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.ReembolsoService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/** Reembolsos a quien puso dinero de su bolsa. Pagar desde aqui: solo administradores (lo valida el servicio). */
@RestController
@RequestMapping("/api/reembolsos")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class ReembolsoController {

    private final ReembolsoService reembolsoService;

    public ReembolsoController(ReembolsoService reembolsoService) {
        this.reembolsoService = reembolsoService;
    }

    /** estado: PENDIENTE (default) o PAGADO. */
    @GetMapping
    public ApiResponse<PageResponse<ReembolsoDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                          @RequestParam(defaultValue = "PENDIENTE") String estado,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(reembolsoService.listar(estado, PageRequest.of(page, Math.min(size, 100)), actor));
    }

    @GetMapping("/total-pendiente")
    public ApiResponse<BigDecimal> totalPendiente(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(reembolsoService.totalPendiente(actor));
    }

    @PostMapping("/{id}/pagar")
    public ApiResponse<ReembolsoDto> pagar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                           @Valid @RequestBody PagarReembolsoRequest request) {
        return ApiResponse.ok("Reembolso pagado", reembolsoService.pagar(id, request, actor));
    }
}
