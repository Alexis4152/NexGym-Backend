package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.ReporteDef;
import com.nexora.sport.dto.reportes.ReporteTablaDtos.ReporteTabla;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.service.ReporteCatalogoService;
import com.nexora.sport.service.ReporteExportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * "Reportes detallados" (catalogo estilo nexora-corporacion). Misma seccion que los tableros de
 * Reportes; los reportes de dinero exigen ademas REPORTES_FINANCIEROS (se valida en el servicio, por
 * reporte). La exportacion usa exactamente el mismo calculo que la pantalla.
 */
@RestController
@RequestMapping("/api/reportes/catalogo")
@PreAuthorize("@sectionAccess.check('REPORTES')")
public class ReporteCatalogoController {

    private final ReporteCatalogoService catalogoService;
    private final ReporteExportService exportService;

    public ReporteCatalogoController(ReporteCatalogoService catalogoService, ReporteExportService exportService) {
        this.catalogoService = catalogoService;
        this.exportService = exportService;
    }

    @GetMapping
    public ApiResponse<List<ReporteDef>> disponibles() {
        return ApiResponse.ok(catalogoService.disponibles());
    }

    @GetMapping("/{tipo}")
    public ApiResponse<ReporteTabla> generar(@AuthenticationPrincipal Usuario actor, @PathVariable String tipo,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @RequestParam(required = false) Long sucursalId) {
        return ApiResponse.ok(catalogoService.generar(actor, tipo, from, to, sucursalId));
    }

    @GetMapping("/{tipo}/export")
    public ResponseEntity<byte[]> exportar(@AuthenticationPrincipal Usuario actor, @PathVariable String tipo,
                                           @RequestParam String format,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(required = false) Long sucursalId) {
        ReporteExportService.Archivo archivo = exportService.exportar(catalogoService.generar(actor, tipo, from, to, sucursalId), format);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(archivo.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(archivo.nombre()).build().toString())
                .body(archivo.bytes());
    }
}
