package com.nexora.sport.controller;

import com.nexora.sport.dto.*;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.CorteCajaService;
import com.nexora.sport.service.MovimientoEfectivoService;
import com.nexora.sport.service.ReporteFinDiaService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/cortes-caja")
@PreAuthorize("@sectionAccess.check('TIENDA')")
public class CorteCajaController {

    private final CorteCajaService corteCajaService;
    private final MovimientoEfectivoService movimientoService;

    public CorteCajaController(CorteCajaService corteCajaService, MovimientoEfectivoService movimientoService) {
        this.corteCajaService = corteCajaService;
        this.movimientoService = movimientoService;
    }

    @GetMapping("/abierto")
    public ApiResponse<CorteCajaDto> abierto(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(corteCajaService.abierto(actor));
    }

    @GetMapping
    public ApiResponse<PageResponse<CorteCajaDto>> listar(@AuthenticationPrincipal Usuario actor,
                                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                                            @RequestParam(required = false) String estado,
                                                            @RequestParam(required = false) Long usuarioId,
                                                            @RequestParam(required = false) Long sucursalId,
                                                            @RequestParam(defaultValue = "0") int page,
                                                            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(corteCajaService.listar(actor, desde, hasta, estado, usuarioId, sucursalId, PageRequest.of(page, size)));
    }

    @GetMapping("/cajeros")
    public ApiResponse<List<CajeroDto>> cajeros(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(corteCajaService.cajeros(actor));
    }

    @GetMapping("/{id}")
    public ApiResponse<CorteCajaDto> obtener(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(corteCajaService.obtener(actor, id));
    }

    @GetMapping("/{id}/resumen")
    public ApiResponse<CorteCajaResumenDto> resumen(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(corteCajaService.resumen(actor, id));
    }

    /** Abrir recibiendo una caja: { cajaRegistradoraId, montoContado, deAcuerdo, confirmacionDiferenciaGrande?, nota? }. */
    @PostMapping("/abrir")
    @PreAuthorize("@sectionAccess.check('TIENDA') and @permisoAccess.check('CAJA_ABRIR')")
    public ApiResponse<CorteCajaDto> abrir(@AuthenticationPrincipal Usuario actor, @Valid @RequestBody AbrirCorteRequest request) {
        return ApiResponse.ok("Corte abierto", corteCajaService.abrir(actor, request));
    }

    /** Cerrar con arqueo: { montoContado, notas?, confirmacionDiferenciaGrande? }. */
    @PostMapping("/{id}/cerrar")
    @PreAuthorize("@sectionAccess.check('TIENDA') and @permisoAccess.check('CAJA_CERRAR')")
    public ApiResponse<CorteCajaDto> cerrar(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                             @Valid @RequestBody CerrarCorteRequest request) {
        return ApiResponse.ok("Corte cerrado", corteCajaService.cerrar(id, actor, request));
    }

    /** Corte de fin de dia: cierre con arqueo + reporte del dia de la caja por correo + caja bloqueada hasta manana. */
    @PostMapping("/{id}/fin-de-dia")
    @PreAuthorize("@sectionAccess.check('TIENDA') and @permisoAccess.check('CAJA_CERRAR')")
    public ApiResponse<CorteCajaDto> finDeDia(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                               @Valid @RequestBody CerrarCorteRequest request) {
        return ApiResponse.ok("Corte de fin de dia realizado", corteCajaService.finDeDia(id, actor, request));
    }

    /** Excel del reporte de fin de dia en el que va el corte (solo dueño o SUPER_ADMIN, se valida en el servicio). */
    @GetMapping("/{id}/reporte-fin-dia.xlsx")
    public ResponseEntity<byte[]> descargarReporteFinDia(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        ReporteFinDiaService.Archivo archivo = corteCajaService.excelFinDia(actor, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(archivo.nombre()).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(archivo.contenido());
    }

    /** Reenvia el reporte de fin de dia del corte a todos sus destinatarios (administradores). */
    @PostMapping("/{id}/reporte-fin-dia/reenviar")
    public ApiResponse<CorteCajaDto> reenviarReporteFinDia(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        CorteCajaDto corte = corteCajaService.reenviarFinDia(actor, id);
        String mensaje = "ENVIADO".equals(corte.finDiaEstado())
                ? "Reporte de fin de día reenviado"
                : "No se pudo enviar el reporte: " + corte.finDiaError();
        return ApiResponse.ok(mensaje, corte);
    }

    /** Resolver la diferencia del arqueo (administradores): { resolucion, nota, responsableId? }. */
    @PostMapping("/{id}/resolver-arqueo")
    public ApiResponse<CorteCajaDto> resolverArqueo(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                                     @Valid @RequestBody ResolverArqueoRequest request) {
        return ApiResponse.ok("Diferencia de arqueo resuelta", corteCajaService.resolverArqueo(id, actor, request));
    }

    @GetMapping("/arqueos/sin-resolver")
    public ApiResponse<Long> arqueosSinResolver(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(corteCajaService.contarArqueosSinResolver(actor));
    }

    /** Cierre forzado por un administrador (valida el nivel en el servicio). */
    @PostMapping("/{id}/forzar-cierre")
    public ApiResponse<CorteCajaDto> forzarCierre(@PathVariable Long id, @AuthenticationPrincipal Usuario actor,
                                                   @Valid @RequestBody ForzarCierreCorteRequest request) {
        return ApiResponse.ok("Corte cerrado", corteCajaService.forzarCierre(id, actor, request));
    }

    @GetMapping("/{id}/movimientos")
    public ApiResponse<List<MovimientoEfectivoDto>> movimientos(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(corteCajaService.movimientos(actor, id));
    }

    /** Movimientos con la caja cerrada que vio este corte al recibir la caja. */
    /** Ventas y pagos de membresia cancelados del turno, con quien los cancelo. */
    @GetMapping("/{id}/cancelaciones")
    public ApiResponse<List<CancelacionCorteDto>> cancelaciones(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(corteCajaService.cancelaciones(actor, id));
    }

    /** Productos de una venta cancelada que aparece en el corte. */
    @GetMapping("/{id}/ventas/{ventaId}/productos")
    public ApiResponse<List<ProductoCancelacionDto>> productosCancelados(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                                         @PathVariable Long ventaId) {
        return ApiResponse.ok(corteCajaService.productosCancelados(actor, id, ventaId));
    }

    @GetMapping("/{id}/movimientos-recibidos")
    public ApiResponse<List<MovimientoEfectivoDto>> movimientosRecibidos(@AuthenticationPrincipal Usuario actor, @PathVariable Long id) {
        return ApiResponse.ok(corteCajaService.movimientosRecibidos(actor, id));
    }

    @PostMapping("/{id}/movimientos")
    public ApiResponse<MovimientoEfectivoDto> registrarMovimiento(@AuthenticationPrincipal Usuario actor, @PathVariable Long id,
                                                                   @Valid @RequestBody MovimientoEfectivoRequest request) {
        return ApiResponse.ok("Movimiento registrado", movimientoService.registrarEnCorteDto(id, request, actor));
    }

    /** Sube un comprobante (ticket de gasto, evidencia de conteo) y devuelve su ruta para el movimiento. */
    @PostMapping(value = "/comprobantes", consumes = "multipart/form-data")
    public ApiResponse<String> subirComprobante(@AuthenticationPrincipal Usuario actor, @RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(movimientoService.subirComprobante(file, actor));
    }
}
