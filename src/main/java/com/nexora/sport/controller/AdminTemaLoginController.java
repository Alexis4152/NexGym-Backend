package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.TemaLoginDtos;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.TemaLoginService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Activa o desactiva el tema de temporada del Login (desde la pantalla Mantenimiento). Solo
 * SUPER_ADMIN: el Login es de plataforma. Lo que lee el Login sin sesion vive en
 * PublicTemaLoginController.
 */
@RestController
@RequestMapping("/api/admin/tema-login")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminTemaLoginController {

    private final TemaLoginService service;

    public AdminTemaLoginController(TemaLoginService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<TemaLoginDtos.Vista> obtener() {
        return ApiResponse.ok(service.obtener());
    }

    @PutMapping
    public ApiResponse<TemaLoginDtos.Vista> actualizar(@Valid @RequestBody TemaLoginDtos.ActualizarRequest request,
                                                       @AuthenticationPrincipal Usuario actor) {
        TemaLoginDtos.Vista vista = service.actualizar(request.temporadaActiva(), actor);
        return ApiResponse.ok(vista.temporadaActiva() ? "Tema de temporada activado" : "Tema de temporada desactivado", vista);
    }
}
