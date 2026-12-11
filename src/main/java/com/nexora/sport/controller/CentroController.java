package com.nexora.sport.controller;

import com.nexora.sport.dto.ApiResponse;
import com.nexora.sport.dto.CentroDto;
import com.nexora.sport.dto.CentroRequest;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.security.TenantScope;
import com.nexora.sport.service.ApartadoPdfService;
import com.nexora.sport.service.CentroService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/centros")
public class CentroController {

    private final CentroService centroService;
    private final ApartadoPdfService apartadoPdfService;
    private final TenantScope tenantScope;
    private final com.nexora.sport.repository.SucursalRepository sucursalRepository;

    public CentroController(CentroService centroService, ApartadoPdfService apartadoPdfService, TenantScope tenantScope,
                            com.nexora.sport.repository.SucursalRepository sucursalRepository) {
        this.centroService = centroService;
        this.apartadoPdfService = apartadoPdfService;
        this.tenantScope = tenantScope;
        this.sucursalRepository = sucursalRepository;
    }

    /** Lo que muestra el menu lateral: el centro en el que se trabaja, su logo y la sucursal activa.
     * Incluye tambien el catalogo publico (para el acceso directo a la tienda en la barra superior)
     * y los datos de transferencia del centro (panel informativo al cobrar por transferencia). */
    public record CentroActualDto(Long id, String nombre, String logoUrl, Long sucursalId, String sucursalNombre,
                                  boolean creditosActivo, java.math.BigDecimal creditoLimiteAlumno,
                                  boolean apartadosPagoTarjeta, String colorPrimario,
                                  boolean catalogoPublicoActivo, String slugPublico,
                                  Integer limiteSucursales,
                                  com.nexora.sport.dto.DatosTransferenciaDto transferencia) {}

    /**
     * Centro en el que trabaja el actor ahora (el suyo, o el que eligio actuar un SUPER_ADMIN o
     * un dueño multi-centro) con su logo, mas su sucursal activa si tiene una. Cualquier usuario
     * autenticado: solo devuelve SU centro, nunca uno ajeno.
     */
    @GetMapping("/actual")
    // Con transaccion: TenantScope lee las sucursales (LAZY) del usuario; sin ella truena
    // (LazyInitializationException) para quien tiene sucursal asignada y el menu pierde el logo.
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ApiResponse<CentroActualDto> actual(@AuthenticationPrincipal Usuario actor) {
        Long centroId;
        try {
            centroId = tenantScope.scopeId(actor);
        } catch (IllegalStateException e) {
            return ApiResponse.ok(null); // SUPER_ADMIN sin centro elegido
        }
        CentroDto c = centroService.obtener(centroId);
        Long sucursalId = null;
        String sucursalNombre = null;
        try {
            sucursalId = tenantScope.sucursalActivaId(actor);
        } catch (IllegalStateException e) {
            // sin sucursal asignada o por elegir: el menu no la muestra
        }
        if (sucursalId != null) {
            sucursalNombre = sucursalRepository.findById(sucursalId)
                    .filter(s -> s.getCentro() != null && s.getCentro().getId().equals(centroId))
                    .map(com.nexora.sport.model.Sucursal::getNombre).orElse(null);
            if (sucursalNombre == null) sucursalId = null;
        }
        return ApiResponse.ok(new CentroActualDto(c.id(), c.nombre(), c.logoUrl(), sucursalId, sucursalNombre,
                c.creditosActivo(), c.creditoLimiteAlumno(), c.apartadosPagoTarjeta(), c.colorPrimario(),
                c.catalogoPublicoActivo(), c.slugPublico(), c.limiteSucursales(), c.transferencia()));
    }

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ApiResponse<List<CentroDto>> listar() {
        return ApiResponse.ok(centroService.listar());
    }

    /**
     * Centros que este actor puede seleccionar/administrar: SUPER_ADMIN -> todos;
     * SUPERVISOR -> su centro "hogar" + centrosAdicionales (multi-centro, seccion 4-5 del
     * encargo); cualquier otro -> solo el suyo (lista de 1, el frontend no muestra selector).
     * Reutiliza la MISMA pantalla SelectCentro.jsx que ya usaba SUPER_ADMIN.
     */
    @GetMapping("/disponibles")
    public ApiResponse<List<CentroDto>> disponibles(@AuthenticationPrincipal Usuario actor) {
        return ApiResponse.ok(centroService.disponiblesPara(actor));
    }

    @GetMapping("/{id}")
    public ApiResponse<CentroDto> obtener(@PathVariable Long id) {
        return ApiResponse.ok(centroService.obtener(id));
    }

    /** Articulos vendibles del centro: para elegir los elegibles a credito a plazo en la configuracion. */
    @GetMapping("/{id}/articulos-vendibles")
    @PreAuthorize("hasRole('SUPER_ADMIN') or @sectionAccess.check('CENTROS')")
    public ApiResponse<List<com.nexora.sport.dto.ArticuloVendibleDto>> articulosVendibles(@AuthenticationPrincipal Usuario actor,
                                                                                          @PathVariable Long id) {
        assertPuedeAdministrar(actor, id);
        return ApiResponse.ok(centroService.articulosVendibles(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ApiResponse<CentroDto> crear(@Valid @RequestBody CentroRequest request) {
        return ApiResponse.ok("Centro creado", centroService.crear(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN') or @sectionAccess.check('CENTROS')")
    public ApiResponse<CentroDto> actualizar(@AuthenticationPrincipal Usuario actor, @PathVariable Long id, @Valid @RequestBody CentroRequest request) {
        assertPuedeAdministrar(actor, id);
        return ApiResponse.ok("Centro actualizado", centroService.actualizar(actor, id, request));
    }

    /** Tope de sucursales del centro (plan contratado). Solo SUPER_ADMIN; null = sin limite. */
    public record LimiteSucursalesRequest(
            @jakarta.validation.constraints.Min(value = 1, message = "El límite debe ser al menos 1") Integer limiteSucursales) {}

    @PutMapping("/{id}/limite-sucursales")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ApiResponse<CentroDto> fijarLimiteSucursales(@PathVariable Long id, @Valid @RequestBody LimiteSucursalesRequest req) {
        return ApiResponse.ok("Límite de sucursales actualizado", centroService.fijarLimiteSucursales(id, req.limiteSucursales()));
    }

    @PostMapping("/{id}/logo")
    @PreAuthorize("hasRole('SUPER_ADMIN') or @sectionAccess.check('CENTROS')")
    public ApiResponse<CentroDto> subirLogo(@AuthenticationPrincipal Usuario actor, @PathVariable Long id, @RequestParam("file") MultipartFile file) {
        assertPuedeAdministrar(actor, id);
        return ApiResponse.ok("Logo actualizado", centroService.subirLogo(id, file));
    }

    /** Nunca deja que un Dueno edite/vea la configuracion de un centro ajeno adivinando el id. */
    private void assertPuedeAdministrar(Usuario actor, Long centroId) {
        if (!tenantScope.canManageCentro(actor, centroId)) {
            throw new com.nexora.sport.exception.ResourceNotFoundException("Centro no encontrado");
        }
    }

    @GetMapping("/{id}/apartados-promo.pdf")
    @PreAuthorize("@sectionAccess.check('TIENDA')")
    public ResponseEntity<byte[]> folletoApartados(@PathVariable Long id, @RequestParam String url) {
        byte[] pdf = apartadoPdfService.generarFolleto(centroService.buscar(id), url);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=apartados.pdf")
                .body(pdf);
    }

    @GetMapping("/{id}/apartados-qr.png")
    @PreAuthorize("@sectionAccess.check('TIENDA')")
    public ResponseEntity<byte[]> qrApartados(@PathVariable Long id, @RequestParam String url) {
        byte[] png = apartadoPdfService.generarQr(url);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(png);
    }
}
