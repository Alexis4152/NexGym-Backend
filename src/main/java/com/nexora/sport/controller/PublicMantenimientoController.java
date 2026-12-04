package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.VentanaMantenimientoDtos;
import com.nexora.sport.service.VentanaMantenimientoService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lo unico publico (sin sesion) de las ventanas de mantenimiento: lo consulta el Login para
 * mostrar el aviso de mantenimiento programado o en curso. data = null si no hay ninguna.
 */
@RestController
@RequestMapping("/api/public/mantenimiento")
public class PublicMantenimientoController {

    private final VentanaMantenimientoService service;

    public PublicMantenimientoController(VentanaMantenimientoService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<VentanaMantenimientoDtos.Vista> actual() {
        return ApiResponse.ok(service.actual().orElse(null));
    }
}
