package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.KioscoDtos.EscaneoRequest;
import com.nexora.sport.dto.KioscoDtos.InfoDto;
import com.nexora.sport.dto.KioscoDtos.ResultadoDto;
import com.nexora.sport.dto.KioscoDtos.VinculacionDto;
import com.nexora.sport.dto.KioscoDtos.VincularRequest;
import com.nexora.sport.service.DispositivoAccesoService;
import com.nexora.sport.service.KioscoService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * La pantalla de la entrada (modo kiosco). Sin sesion: se identifica con el token del
 * dispositivo en el encabezado X-Kiosco-Token, que solo sirve para esto.
 */
@RestController
@RequestMapping("/api/public/kiosco")
public class KioscoController {

    public static final String TOKEN_HEADER = "X-Kiosco-Token";

    private final DispositivoAccesoService dispositivoService;
    private final KioscoService kioscoService;

    public KioscoController(DispositivoAccesoService dispositivoService, KioscoService kioscoService) {
        this.dispositivoService = dispositivoService;
        this.kioscoService = kioscoService;
    }

    /** Marca de una pantalla por su enlace (p. ej. /plaza), para mostrarla antes de vincular. */
    @GetMapping("/pantalla/{enlace}")
    public ApiResponse<com.nexora.sport.dto.KioscoDtos.PantallaDto> pantalla(@PathVariable String enlace) {
        return ApiResponse.ok(dispositivoService.pantalla(enlace));
    }

    @PostMapping("/vincular")
    public ApiResponse<VinculacionDto> vincular(@Valid @RequestBody VincularRequest request) {
        return ApiResponse.ok("Dispositivo vinculado", dispositivoService.vincular(request.codigo(), request.enlace()));
    }

    @GetMapping("/info")
    public ApiResponse<InfoDto> info(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        return ApiResponse.ok(dispositivoService.info(dispositivoService.autenticar(token)));
    }

    @PostMapping("/escaneo")
    public ApiResponse<ResultadoDto> escanear(@RequestHeader(value = TOKEN_HEADER, required = false) String token,
                                              @Valid @RequestBody EscaneoRequest request) {
        return ApiResponse.ok(kioscoService.escanear(token, request));
    }
}
