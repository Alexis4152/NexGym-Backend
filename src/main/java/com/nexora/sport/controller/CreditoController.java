package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.CreditoDtos.*;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.CreditoService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Creditos (fiado) a alumnos. Vive bajo la seccion TIENDA; cada operacion pide ademas su
 * permiso CREDITOS_* y que el centro tenga el modulo activo (ver CreditoService).
 */
@RestController
@RequestMapping("/api/creditos")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class CreditoController {

    private final CreditoService creditoService;

    public CreditoController(CreditoService creditoService) {
        this.creditoService = creditoService;
    }

    /** Cuentas con saldo (deudores) y el total por cobrar. */
    @GetMapping
    public ApiResponse<ResumenDto> resumen(@AuthenticationPrincipal Usuario actor, @RequestParam(required = false) String q) {
        return ApiResponse.ok(creditoService.resumen(actor, q));
    }

    /** Cuenta del alumno de un QR escaneado (para el POS). */
    @GetMapping("/por-qr/{codigoQr}")
    public ApiResponse<CuentaDto> porQr(@AuthenticationPrincipal Usuario actor, @PathVariable String codigoQr) {
        return ApiResponse.ok(creditoService.cuentaPorQr(actor, codigoQr));
    }

    /** Alumno por nombre y telefono, para vender a credito a quien no trae su QR. */
    @GetMapping("/buscar-alumnos")
    public ApiResponse<java.util.List<AlumnoCreditoDto>> buscarAlumnos(@AuthenticationPrincipal Usuario actor,
                                                                       @RequestParam String nombre, @RequestParam String telefono) {
        return ApiResponse.ok(creditoService.buscarAlumnos(actor, nombre, telefono));
    }

    /** Cuenta de un alumno identificado con su identificacion oficial (para el POS). */
    @GetMapping("/alumnos/{alumnoId}/cuenta")
    public ApiResponse<CuentaDto> cuenta(@AuthenticationPrincipal Usuario actor, @PathVariable Long alumnoId) {
        return ApiResponse.ok(creditoService.cuentaPorAlumno(actor, alumnoId));
    }

    @GetMapping("/alumnos/{alumnoId}")
    public ApiResponse<DetalleDto> detalle(@AuthenticationPrincipal Usuario actor, @PathVariable Long alumnoId) {
        return ApiResponse.ok(creditoService.detalle(actor, alumnoId));
    }

    /** Dar o quitar el credito a un alumno. */
    @PutMapping("/alumnos/{alumnoId}/autorizacion")
    public ApiResponse<CuentaDto> autorizar(@AuthenticationPrincipal Usuario actor, @PathVariable Long alumnoId,
                                            @Valid @RequestBody AutorizarRequest request) {
        return ApiResponse.ok(request.autorizado() ? "Crédito autorizado" : "Crédito retirado",
                creditoService.autorizar(actor, alumnoId, request.autorizado()));
    }

    /** Reactivar el credito de un alumno bloqueado por el tope del credito a plazo (solo el dueño). */
    @PostMapping("/alumnos/{alumnoId}/reactivar-plazos")
    public ApiResponse<CuentaDto> desbloquearPlazos(@AuthenticationPrincipal Usuario actor, @PathVariable Long alumnoId) {
        return ApiResponse.ok("Crédito reactivado", creditoService.desbloquearPlazos(actor, alumnoId));
    }

    @PostMapping("/alumnos/{alumnoId}/abonos")
    public ApiResponse<MovimientoDto> abonar(@AuthenticationPrincipal Usuario actor, @PathVariable Long alumnoId,
                                             @Valid @RequestBody AbonoRequest request) {
        return ApiResponse.ok("Abono registrado", creditoService.abonar(actor, alumnoId, request));
    }

    /** Perdonar un interes por deuda (solo el dueño). */
    @PostMapping("/intereses/{interesId}/perdonar")
    public ApiResponse<MovimientoDto> perdonarInteres(@AuthenticationPrincipal Usuario actor, @PathVariable Long interesId,
                                                      @Valid @RequestBody CancelarAbonoRequest request) {
        return ApiResponse.ok("Interés perdonado", creditoService.perdonarInteres(actor, interesId, request.motivo()));
    }

    @PostMapping("/abonos/{abonoId}/cancelar")
    public ApiResponse<MovimientoDto> cancelarAbono(@AuthenticationPrincipal Usuario actor, @PathVariable Long abonoId,
                                                    @Valid @RequestBody CancelarAbonoRequest request) {
        return ApiResponse.ok("Abono cancelado", creditoService.cancelarAbono(actor, abonoId, request.motivo()));
    }
}
