package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.CompraDto;
import com.nexora.sport.dto.CompraRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.CompraService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/compras")
@PreAuthorize("@sectionAccess.check('COMPRAS')")
public class CompraController {

    private final CompraService compraService;

    public CompraController(CompraService compraService) {
        this.compraService = compraService;
    }

    @GetMapping
    public ApiResponse<PageResponse<CompraDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(compraService.listar(actor, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"))));
    }

    @PostMapping
    public ApiResponse<CompraDto> crear(@AuthenticationPrincipal Usuario actor, @Valid @RequestBody CompraRequest request) {
        return ApiResponse.ok("Compra registrada", compraService.crear(actor, request));
    }

    /** Cajas del centro con un corte abierto, para elegir de cual sale el efectivo de la compra. */
    @GetMapping("/cajas-con-corte")
    public ApiResponse<java.util.List<CompraService.CajaConCorteDto>> cajasConCorte(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(compraService.cajasConCorteAbierto(actor));
    }

    /** Recibe la compra: aplica a cada sucursal la cantidad definida y actualiza el inventario. */
    @PostMapping("/{id}/recibir")
    public ApiResponse<CompraDto> recibir(@PathVariable Long id, @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Compra recibida: se actualizo el inventario de cada sucursal",
                compraService.recibir(id, actor));
    }

    /** Alias anterior (compatibilidad): equivale a recibir. */
    @PostMapping("/{id}/marcar-realizada")
    public ApiResponse<CompraDto> marcarRealizada(@PathVariable Long id, @AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok("Compra recibida: se actualizo el inventario de cada sucursal",
                compraService.marcarRealizada(id, actor));
    }
}
