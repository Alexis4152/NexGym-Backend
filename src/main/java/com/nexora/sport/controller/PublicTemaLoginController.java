package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.TemaLoginDtos;
import com.nexora.sport.service.TemaLoginService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lo consulta el Login sin sesion para saber si muestra el tema de temporada del mes. */
@RestController
@RequestMapping("/api/public/tema-login")
public class PublicTemaLoginController {

    private final TemaLoginService service;

    public PublicTemaLoginController(TemaLoginService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<TemaLoginDtos.Vista> actual() {
        return ApiResponse.ok(service.obtener());
    }
}
