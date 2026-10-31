package com.nexora.sport.controller;

import com.nexora.sport.dto.*;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.CajaRegistradoraService;
import com.nexora.sport.service.CorteCajaService;
import com.nexora.sport.service.DestinatariosReporteCajaService;
import com.nexora.sport.service.MovimientoEfectivoService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Cajas registradoras (cajones fisicos) por sucursal. Alta/edicion y mover efectivo con la caja
 * cerrada: solo administradores de esa sucursal (lo valida el servicio). */
@RestController
@RequestMapping("/api/cajas-registradoras")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class CajaRegistradoraController {

    private final CajaRegistradoraService cajaService;
    private final MovimientoEfectivoService movimientoService;
    private final CorteCajaService corteCajaService;
    private final DestinatariosReporteCajaService destinatariosService;

    public CajaRegistradoraController(CajaRegistradoraService cajaService, MovimientoEfectivoService movimientoService,
                                      CorteCajaService corteCajaService, DestinatariosReporteCajaService destinatariosService) {
        this.cajaService = cajaService;
        this.movimientoService = movimientoService;
        this.corteCajaService = corteCajaService;
        this.destinatariosService = destinatariosService;
    }

    /** Reabrir una caja que ya hizo su corte de fin de dia (administradores). */
    @PostMapping("/{id}/reabrir-dia")
    public ApiResponse<CajaRegistradoraEstadoDto> reabrirDia(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok("Caja reabierta", cajaService.reabrirDia(id, actor));
    }

    /** "Ultimas entregas de caja" entre turnos (administradores). */
    @GetMapping("/entregas")
    public ApiResponse<PageResponse<EntregaCajaDto>> entregas(@AuthenticationPrincipal Usuario actor,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(corteCajaService.entregas(actor, PageRequest.of(page, Math.min(size, 100))));
    }

    @GetMapping("/entregas/sin-resolver")
    public ApiResponse<Long> entregasSinResolver(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(corteCajaService.contarEntregasSinResolver(actor));
    }

    /** Resolver la diferencia de una entrega: { resolucion, nota, responsableId?, monto?, ocurridoEn?, personaId?, destino? }. */
    @PostMapping("/entregas/{corteId}/resolver")
    public ApiResponse<EntregaCajaDto> resolverEntrega(@AuthenticationPrincipal Usuario actor, @PathVariable Long corteId,
                                                       @Valid @RequestBody ResolverEntregaRequest request) {
        return ApiResponse.ok("Diferencia resuelta", corteCajaService.resolverEntrega(corteId, actor, request));
    }

    /** A quien le llega el reporte de fin de dia (verlo: administradores; cambiarlo: dueño o SUPER_ADMIN). */
    @GetMapping("/destinatarios-reporte")
    public ApiResponse<DestinatariosReporteDto> destinatarios(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(destinatariosService.obtener(actor));
    }

    @PutMapping("/destinatarios-reporte")
    public ApiResponse<DestinatariosReporteDto> actualizarDestinatarios(@AuthenticationPrincipal Usuario actor,
                                                                        @Valid @RequestBody DestinatariosReporteRequest request) {
        return ApiResponse.ok("Destinatarios guardados", destinatariosService.actualizar(request, actor));
    }

    /** Cajas visibles con su estado: en uso, o cerrada con lo que recibira el siguiente turno. */
    @GetMapping
    public ApiResponse<List<CajaRegistradoraEstadoDto>> listar(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(cajaService.listarEstado(actor));
    }

    @PostMapping
    public ApiResponse<CajaRegistradoraEstadoDto> crear(@AuthenticationPrincipal Usuario actor,
                                                        @Valid @RequestBody CajaRegistradoraRequest request) {
        return ApiResponse.ok("Caja creada", cajaService.crear(request, actor));
    }

    @PutMapping("/{id}")
    public ApiResponse<CajaRegistradoraEstadoDto> actualizar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                             @Valid @RequestBody CajaRegistradoraRequest request) {
        return ApiResponse.ok("Caja actualizada", cajaService.actualizar(id, request, actor));
    }

    /** Retirar o agregar efectivo con la caja cerrada (entre turnos). */
    @PostMapping("/{id}/movimientos")
    public ApiResponse<MovimientoEfectivoDto> movimientoConCajaCerrada(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                                       @Valid @RequestBody MovimientoEfectivoRequest request) {
        return ApiResponse.ok("Movimiento registrado",
                movimientoService.toDto(movimientoService.registrarConCajaCerrada(id, request, actor)));
    }

    /** Personal del centro, para "quien retiro el dinero" / "quien reporto el conteo". */
    @GetMapping("/personas")
    public ApiResponse<List<CajeroDto>> personas(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(cajaService.personas(actor));
    }
}
