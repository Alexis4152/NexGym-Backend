package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.publico.AvisoMisClasesRequest;
import com.nexora.sport.dto.publico.MisClasesDto;
import com.nexora.sport.service.MisClasesService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/** Enlace personal del alumno, sin sesion: el token es la credencial (ver MisClasesService). */
@RestController
@RequestMapping("/api/public/mis-clases/{token}")
public class PublicMisClasesController {

    private final MisClasesService misClasesService;

    public PublicMisClasesController(MisClasesService misClasesService) {
        this.misClasesService = misClasesService;
    }

    @GetMapping
    public ApiResponse<MisClasesDto> ver(@PathVariable String token) {
        return ApiResponse.ok(misClasesService.ver(token));
    }

    @PostMapping("/avisos")
    public ApiResponse<MisClasesDto> avisar(@PathVariable String token, @Valid @RequestBody AvisoMisClasesRequest request) {
        misClasesService.avisar(token, request.inscripcionId(), request.fecha(), request.motivo());
        return ApiResponse.ok("Listo, avisaste que no irás: tu lugar de ese día queda libre", misClasesService.ver(token));
    }

    @DeleteMapping("/avisos/{avisoId}")
    public ApiResponse<MisClasesDto> quitarAviso(@PathVariable String token, @PathVariable Long avisoId) {
        misClasesService.quitarAviso(token, avisoId);
        return ApiResponse.ok("Listo, vuelves a tener tu lugar ese día", misClasesService.ver(token));
    }

    @PostMapping("/reservas/{reservaId}/cancelar")
    public ApiResponse<MisClasesDto> cancelarReserva(@PathVariable String token, @PathVariable Long reservaId) {
        misClasesService.cancelarReserva(token, reservaId);
        return ApiResponse.ok("Reserva cancelada: tu lugar queda libre", misClasesService.ver(token));
    }
}
