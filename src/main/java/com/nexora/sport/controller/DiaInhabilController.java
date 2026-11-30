package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.DiaInhabilDto;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.security.TenantScope;
import com.nexora.sport.service.CalendarioCentroService;
import jakarta.validation.Valid;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Dias festivos/inhabiles del centro (se configuran junto con sus dias de operacion). */
@RestController
@RequestMapping("/api/centros/{centroId}/dias-inhabiles")
@PreAuthorize("hasRole('SUPER_ADMIN') or @sectionAccess.check('CENTROS')")
public class DiaInhabilController {

    private final CalendarioCentroService calendario;
    private final TenantScope tenantScope;

    public DiaInhabilController(CalendarioCentroService calendario, TenantScope tenantScope) {
        this.calendario = calendario;
        this.tenantScope = tenantScope;
    }

    @GetMapping
    public ApiResponse<List<DiaInhabilDto>> listar(@AuthenticationPrincipal Usuario actor, @PathVariable Long centroId) {
        assertCentro(actor, centroId);
        return ApiResponse.ok(calendario.listar(centroId));
    }

    @PostMapping
    public ApiResponse<DiaInhabilDto> agregar(@AuthenticationPrincipal Usuario actor, @PathVariable Long centroId,
                                             @Valid @RequestBody DiaInhabilDto request) {
        assertCentro(actor, centroId);
        return ApiResponse.ok("Día inhábil registrado", calendario.agregar(centroId, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> eliminar(@AuthenticationPrincipal Usuario actor, @PathVariable Long centroId, @PathVariable Long id) {
        assertCentro(actor, centroId);
        calendario.eliminar(centroId, id);
        return ApiResponse.ok("Día inhábil eliminado", null);
    }

    private void assertCentro(Usuario actor, Long centroId) {
        if (!tenantScope.canManageCentro(actor, centroId)) throw new AccessDeniedException("No puedes administrar este centro");
    }
}
