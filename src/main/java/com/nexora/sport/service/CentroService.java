package com.nexora.sport.service;

import com.nexora.sport.dto.CentroDto;
import com.nexora.sport.dto.CentroRequest;
import com.nexora.sport.dto.DomicilioDto;
import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.ArticuloInventario;
import com.nexora.sport.model.Centro;
import com.nexora.sport.model.MembresiaPlan;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.ArticuloInventarioRepository;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.MembresiaPlanRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class CentroService {

    private static final Set<String> LOGO_TIPOS_PERMITIDOS = Set.of("image/png", "image/jpeg", "image/webp");
    private static final long LOGO_TAMANIO_MAXIMO = 3L * 1024 * 1024; // 3MB

    private final CentroRepository centroRepository;
    private final RolService rolService;
    private final CajaService cajaService;
    private final SucursalService sucursalService;
    private final FileStorageService fileStorageService;
    private final TenantScope tenantScope;
    private final CodigoPostalService codigoPostalService;
    private final MembresiaPlanRepository membresiaPlanRepository;
    private final ArticuloInventarioRepository articuloInventarioRepository;

    public CentroService(CentroRepository centroRepository, RolService rolService, CajaService cajaService,
                          SucursalService sucursalService, FileStorageService fileStorageService, TenantScope tenantScope,
                          CodigoPostalService codigoPostalService, MembresiaPlanRepository membresiaPlanRepository,
                          ArticuloInventarioRepository articuloInventarioRepository) {
        this.codigoPostalService = codigoPostalService;
        this.centroRepository = centroRepository;
        this.rolService = rolService;
        this.cajaService = cajaService;
        this.sucursalService = sucursalService;
        this.fileStorageService = fileStorageService;
        this.tenantScope = tenantScope;
        this.membresiaPlanRepository = membresiaPlanRepository;
        this.articuloInventarioRepository = articuloInventarioRepository;
    }

    @Transactional(readOnly = true)
    public List<CentroDto> listar() {
        return centroRepository.findAll().stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<CentroDto> disponiblesPara(Usuario actorPrincipal) {
        if (tenantScope.isSuperAdmin(actorPrincipal)) {
            return listar();
        }
        // actorPrincipal (@AuthenticationPrincipal) quedo detached de su sesion original
        // (spring.jpa.open-in-view=false) -- recargarlo aqui es necesario antes de tocar
        // centrosAdicionales (coleccion @Lazy), o revienta con LazyInitializationException.
        Usuario actor = tenantScope.actorConAsociacionesCargadas(actorPrincipal);
        List<Centro> centros = new ArrayList<>();
        if (actor.getCentro() != null) centros.add(actor.getCentro());
        if (tenantScope.isSupervisor(actor)) centros.addAll(actor.getCentrosAdicionales());
        return centros.stream().distinct().map(this::toDto).toList();
    }

    /** Articulos vendibles del centro, para elegir los elegibles a credito a plazo en la configuracion. */
    @Transactional(readOnly = true)
    public List<com.nexora.sport.dto.ArticuloVendibleDto> articulosVendibles(Long centroId) {
        return articuloInventarioRepository.findByCentroIdAndVendibleTrueAndActivoTrueAndDeletedAtIsNull(centroId).stream()
                .map(a -> new com.nexora.sport.dto.ArticuloVendibleDto(a.getId(), a.getNombre(),
                        a.getSucursal() != null ? a.getSucursal().getNombre() : null))
                .toList();
    }

    @Transactional(readOnly = true)
    public CentroDto obtener(Long id) {
        return toDto(buscar(id));
    }

    public Centro buscar(Long id) {
        return centroRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Centro no encontrado"));
    }

    @Transactional
    public CentroDto crear(CentroRequest request) {
        Centro centro = new Centro();
        aplicar(centro, request);
        // crear() esta restringido a SUPER_ADMIN en el controller, asi que aqui se aplica directo.
        centro.setHoraCierreAutomaticoCorte(request.horaCierreAutomaticoCorte());
        centro.setUltimoCierreAutomaticoEn(java.time.LocalDateTime.now());
        centro.setLimiteSucursales(request.limiteSucursales());
        centro = centroRepository.save(centro);
        rolService.seedRolesPorDefecto(centro);
        cajaService.seedCategoriasPorDefecto(centro);
        sucursalService.seedSucursalPorDefecto(centro);
        return toDto(centro);
    }

    @Transactional
    public CentroDto actualizar(Usuario actor, Long id, CentroRequest request) {
        if (request.domicilio() == null) {
            throw new FieldConflictException("domicilio", "El domicilio del centro es obligatorio");
        }
        if (codigoPostalService.esInexistente(request.domicilio().codigoPostal())) {
            throw new FieldConflictException("domicilio.codigoPostal", "Ese codigo postal no existe en el catalogo de SEPOMEX");
        }
        Centro centro = buscar(id);
        TopeDescuento.validarConfiguracion(actor, centro.getMontoMaximoDescuentoApartado(), centro.getPorcentajeMaximoDescuentoApartado(),
                request.montoMaximoDescuentoApartado(), request.porcentajeMaximoDescuentoApartado());
        validarCambioDeCreditos(actor, centro, request);
        aplicarPagosEnLinea(actor, centro, request);
        aplicarHoraCierreAutomatico(actor, centro, request);
        aplicarLimiteSucursales(actor, centro, request);
        aplicar(centro, request);
        centro = centroRepository.save(centro);
        sucursalService.heredarDomicilioDelCentro(centro);
        return toDto(centro);
    }

    /** Fija (o quita, con null) el tope de sucursales del centro. Endpoint exclusivo del SUPER_ADMIN. */
    @Transactional
    public CentroDto fijarLimiteSucursales(Long id, Integer limite) {
        Centro centro = buscar(id);
        centro.setLimiteSucursales(limite);
        return toDto(centroRepository.save(centro));
    }

    @Transactional
    public CentroDto subirLogo(Long id, MultipartFile file) {
        Centro centro = buscar(id);
        String rutaAnterior = centro.getLogoUrl();
        String ruta = fileStorageService.guardar("centros", centro.getId(), file, LOGO_TIPOS_PERMITIDOS, LOGO_TAMANIO_MAXIMO);
        centro.setLogoUrl(ruta);
        centro = centroRepository.save(centro);
        if (rutaAnterior != null) fileStorageService.eliminar(rutaAnterior);
        return toDto(centro);
    }

    private void aplicar(Centro centro, CentroRequest request) {
        centro.setNombre(request.nombre());
        centro.setTelefono(request.telefono());
        centro.setEmailContacto(request.emailContacto());
        if (request.domicilio() != null) {
            centro.setDomicilio(request.domicilio().aEntidad());
            centro.setDireccion(centro.getDomicilio().formatear(250));
        }
        if (request.colorPrimario() != null) centro.setColorPrimario(request.colorPrimario());
        if (request.catalogoPublicoActivo() != null) centro.setCatalogoPublicoActivo(request.catalogoPublicoActivo());
        if (request.apartadosActivo() != null) centro.setApartadosActivo(request.apartadosActivo());
        if (request.horasApartadoDefault() != null) centro.setHorasApartadoDefault(request.horasApartadoDefault());
        centro.setMontoMaximoDescuentoApartado(request.montoMaximoDescuentoApartado());
        centro.setPorcentajeMaximoDescuentoApartado(request.porcentajeMaximoDescuentoApartado());
        if (request.permitirAccesoConAdeudo() != null) centro.setPermitirAccesoConAdeudo(request.permitirAccesoConAdeudo());
        if (request.diasInactividadRiesgo() != null) centro.setDiasInactividadRiesgo(request.diasInactividadRiesgo());
        if (request.notificacionesMembresiaActivo() != null) centro.setNotificacionesMembresiaActivo(request.notificacionesMembresiaActivo());
        if (request.notificacionesClaseActivo() != null) centro.setNotificacionesClaseActivo(request.notificacionesClaseActivo());
        if (request.notificacionesEmailActivo() != null) centro.setNotificacionesEmailActivo(request.notificacionesEmailActivo());
        if (request.notificacionesInternoActivo() != null) centro.setNotificacionesInternoActivo(request.notificacionesInternoActivo());
        if (request.notificacionesDiasAntesVencimiento() != null) centro.setNotificacionesDiasAntesVencimiento(request.notificacionesDiasAntesVencimiento());
        if (request.notificacionesHorasAntesClase() != null) centro.setNotificacionesHorasAntesClase(request.notificacionesHorasAntesClase());
        // La hora de cierre automatico del corte NO se aplica aqui: solo el SUPER_ADMIN puede
        // cambiarla (ver aplicarHoraCierreAutomatico, llamado desde actualizar/crear).
        if (request.conteoCiego() != null) centro.setConteoCiego(request.conteoCiego());
        if (request.creditosActivo() != null) {
            java.math.BigDecimal interesDeuda = positivo(request.creditoInteresDeuda());
            Integer dias = interesDeuda == null ? null
                    : request.creditoInteresDeudaDias() != null ? request.creditoInteresDeudaDias() : Integer.valueOf(30);
            // Si cambia la regla (o se vuelve a prender el modulo), el conteo de dias empieza hoy:
            // nunca se cobra interes de antes.
            if (interesDeuda == null) {
                centro.setCreditoInteresDeudaDesde(null);
            } else if (!igual(interesDeuda, centro.getCreditoInteresDeuda()) || !dias.equals(centro.getCreditoInteresDeudaDias())
                    || (request.creditosActivo() && !centro.isCreditosActivo())) {
                centro.setCreditoInteresDeudaDesde(java.time.LocalDateTime.now());
            }
            centro.setCreditosActivo(request.creditosActivo());
            centro.setCreditoLimiteAlumno(positivo(request.creditoLimiteAlumno()));
            centro.setCreditoInteresVenta(positivo(request.creditoInteresVenta()));
            centro.setCreditoInteresDeuda(interesDeuda);
            centro.setCreditoInteresDeudaDias(dias);
        }
        aplicarCreditoPlazos(centro, request);
        if (request.operaDomingos() != null) centro.setOperaDomingos(request.operaDomingos());

        String slug = request.slugPublico();
        if (slug == null || slug.isBlank()) {
            slug = centro.getSlugPublico() != null ? centro.getSlugPublico() : slugify(request.nombre());
        }
        if (!slug.equals(centro.getSlugPublico()) && centroRepository.existsBySlugPublico(slug)) {
            throw new FieldConflictException("slugPublico", "Ese enlace publico ya esta en uso");
        }
        centro.setSlugPublico(slug);
    }

    /** Credito a plazo (regimen aparte): toggle, mora, plazos y los planes/articulos elegibles (solo del centro). */
    private void aplicarCreditoPlazos(Centro centro, CentroRequest request) {
        if (request.creditoPlazosActivo() != null) centro.setCreditoPlazosActivo(request.creditoPlazosActivo());
        if (request.creditoMoraSemanal() != null) centro.setCreditoMoraSemanal(request.creditoMoraSemanal());
        if (request.creditoMembresiaPlazoMeses() != null) centro.setCreditoMembresiaPlazoMeses(request.creditoMembresiaPlazoMeses());
        if (request.creditoMembresiaPlazoMaxMeses() != null) centro.setCreditoMembresiaPlazoMaxMeses(request.creditoMembresiaPlazoMaxMeses());
        if (request.creditoProductoDiaPago() != null && !request.creditoProductoDiaPago().isBlank()) {
            try {
                centro.setCreditoProductoDiaPago(java.time.DayOfWeek.valueOf(request.creditoProductoDiaPago().trim().toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Día de pago de productos no válido");
            }
        }
        if (request.creditoPlazosTodosPlanes() != null) centro.setCreditoPlazosTodosPlanes(request.creditoPlazosTodosPlanes());
        if (request.creditoPlazosTodosArticulos() != null) centro.setCreditoPlazosTodosArticulos(request.creditoPlazosTodosArticulos());
        if (centro.getCreditoMembresiaPlazoMeses() != null && centro.getCreditoMembresiaPlazoMaxMeses() != null
                && centro.getCreditoMembresiaPlazoMaxMeses() < centro.getCreditoMembresiaPlazoMeses()) {
            throw new IllegalArgumentException("El plazo máximo debe ser mayor o igual al plazo de la membresía");
        }
        if (request.creditoPlanIds() != null) {
            centro.getCreditoPlanes().clear();
            membresiaPlanRepository.findAllById(request.creditoPlanIds()).stream()
                    .filter(p -> p.getCentro() != null && p.getCentro().getId().equals(centro.getId()))
                    .forEach(centro.getCreditoPlanes()::add);
        }
        if (request.creditoArticuloIds() != null) {
            centro.getCreditoArticulos().clear();
            articuloInventarioRepository.findAllById(request.creditoArticuloIds()).stream()
                    .filter(a -> a.getCentro() != null && a.getCentro().getId().equals(centro.getId()))
                    .forEach(centro.getCreditoArticulos()::add);
        }
    }

    /** La hora de cierre automatico del corte solo la configura el SUPER_ADMIN; cualquier otro
     * (aunque tenga la seccion CENTROS) puede guardar el resto del centro mientras no la cambie. */
    private void aplicarHoraCierreAutomatico(Usuario actor, Centro centro, CentroRequest request) {
        if (java.util.Objects.equals(centro.getHoraCierreAutomaticoCorte(), request.horaCierreAutomaticoCorte())) return;
        if (!tenantScope.isSuperAdmin(actor)) {
            throw new IllegalStateException("Solo el super administrador puede configurar el cierre automatico del corte");
        }
        centro.setHoraCierreAutomaticoCorte(request.horaCierreAutomaticoCorte());
        // El siguiente cierre es la proxima vez que llegue la hora nueva, nunca en este momento:
        // poner una hora que ya paso no cierra de golpe los cortes de quien esta cobrando.
        centro.setUltimoCierreAutomaticoEn(java.time.LocalDateTime.now());
    }

    /** El limite de sucursales (plan contratado) solo lo asigna el SUPER_ADMIN; null = sin limite.
     * Si lo manda alguien mas (p. ej. el Dueño guardando su configuracion, cuyo formulario no incluye
     * este campo) se ignora sin error para no romper el guardado del resto del centro. */
    private void aplicarLimiteSucursales(Usuario actor, Centro centro, CentroRequest request) {
        if (java.util.Objects.equals(centro.getLimiteSucursales(), request.limiteSucursales())) return;
        if (!tenantScope.isSuperAdmin(actor)) return;
        centro.setLimiteSucursales(request.limiteSucursales());
    }

    /** Tarjeta: solo SUPER_ADMIN. Cuenta para transferencias: solo el Dueño (es a donde llega el dinero). */
    private void aplicarPagosEnLinea(Usuario actor, Centro c, CentroRequest r) {
        if (r.apartadosPagoTarjeta() != null && r.apartadosPagoTarjeta() != c.isApartadosPagoTarjeta()) {
            if (!tenantScope.isSuperAdmin(actor)) {
                throw new IllegalStateException("Solo el super administrador puede habilitar el pago con tarjeta");
            }
            c.setApartadosPagoTarjeta(r.apartadosPagoTarjeta());
        }
        com.nexora.sport.dto.DatosTransferenciaDto t = r.transferencia();
        if (t == null) return;
        var nuevo = new com.nexora.sport.dto.DatosTransferenciaDto(t.activa(), limpio(t.banco()), limpio(t.titular()),
                limpio(t.clabe()), limpio(t.cuenta()), limpio(t.instrucciones()));
        if (nuevo.equals(com.nexora.sport.dto.DatosTransferenciaDto.de(c))) return;
        if (!tenantScope.isSupervisorOSuperior(actor)) {
            throw new IllegalStateException("Solo el dueño puede cambiar la cuenta para transferencias");
        }
        if (nuevo.clabe() != null && !com.nexora.sport.util.Clabe.esValida(nuevo.clabe())) {
            throw new FieldConflictException("transferencia.clabe", "Esa CLABE no es válida: revisa los 18 números");
        }
        if (nuevo.activa() && (nuevo.banco() == null || nuevo.titular() == null || (nuevo.clabe() == null && nuevo.cuenta() == null))) {
            throw new IllegalArgumentException("Para recibir transferencias captura el banco, el titular y la CLABE (o la cuenta)");
        }
        c.setTransferenciaActiva(nuevo.activa());
        c.setTransferenciaBanco(nuevo.banco());
        c.setTransferenciaTitular(nuevo.titular());
        c.setTransferenciaClabe(nuevo.clabe());
        c.setTransferenciaCuenta(nuevo.cuenta());
        c.setTransferenciaInstrucciones(nuevo.instrucciones());
    }

    private static String limpio(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Las reglas de credito (modulo, limite, intereses y el regimen a plazo) solo las cambia el Dueño. */
    private void validarCambioDeCreditos(Usuario actor, Centro c, CentroRequest r) {
        if (tenantScope.isSupervisorOSuperior(actor)) return;
        if (r.creditosActivo() != null) {
            boolean igual = r.creditosActivo() == c.isCreditosActivo()
                    && igual(positivo(r.creditoLimiteAlumno()), c.getCreditoLimiteAlumno())
                    && igual(positivo(r.creditoInteresVenta()), c.getCreditoInteresVenta())
                    && igual(positivo(r.creditoInteresDeuda()), c.getCreditoInteresDeuda())
                    && (c.getCreditoInteresDeuda() == null || java.util.Objects.equals(r.creditoInteresDeudaDias(), c.getCreditoInteresDeudaDias()));
            if (!igual) throw new IllegalStateException("Solo el dueño puede cambiar las reglas de los créditos");
        }
        boolean tocaPlazos = r.creditoPlazosActivo() != null || r.creditoMoraSemanal() != null
                || r.creditoMembresiaPlazoMeses() != null || r.creditoMembresiaPlazoMaxMeses() != null
                || r.creditoProductoDiaPago() != null
                || r.creditoPlazosTodosPlanes() != null || r.creditoPlazosTodosArticulos() != null
                || r.creditoPlanIds() != null || r.creditoArticuloIds() != null;
        if (tocaPlazos) throw new IllegalStateException("Solo el dueño puede cambiar las reglas de los créditos");
    }

    private static java.math.BigDecimal positivo(java.math.BigDecimal n) {
        return n != null && n.signum() > 0 ? n : null;
    }

    private static boolean igual(java.math.BigDecimal a, java.math.BigDecimal b) {
        return a == null || b == null ? a == b : a.compareTo(b) == 0;
    }

    private String slugify(String nombre) {
        String normalized = Normalizer.normalize(nombre, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        String base = normalized.toLowerCase().trim().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        String slug = base;
        int suffix = 1;
        while (centroRepository.existsBySlugPublico(slug)) {
            slug = base + "-" + (++suffix);
        }
        return slug;
    }

    public CentroDto toDto(Centro c) {
        return new CentroDto(c.getId(), c.getNombre(), c.getSlugPublico(), c.isCatalogoPublicoActivo(),
                c.getColorPrimario(), c.getLogoUrl(), c.getTelefono(), c.getEmailContacto(), c.getDireccion(),
                DomicilioDto.de(c.getDomicilio()), c.isActivo(), c.isApartadosActivo(), c.getHorasApartadoDefault(),
                c.getMontoMaximoDescuentoApartado(), c.getPorcentajeMaximoDescuentoApartado(),
                c.isPermitirAccesoConAdeudo(), c.getDiasInactividadRiesgo(),
                c.isNotificacionesMembresiaActivo(), c.isNotificacionesClaseActivo(),
                c.isNotificacionesEmailActivo(), c.isNotificacionesInternoActivo(),
                c.getNotificacionesDiasAntesVencimiento(), c.getNotificacionesHorasAntesClase(),
                c.getHoraCierreAutomaticoCorte(), c.isConteoCiego(), c.isOperaDomingos(),
                c.isCreditosActivo(), c.getCreditoLimiteAlumno(),
                c.getCreditoInteresVenta(), c.getCreditoInteresDeuda(), c.getCreditoInteresDeudaDias(),
                c.isCreditoPlazosActivo(), c.getCreditoMoraSemanal(), c.getCreditoMembresiaPlazoMeses(),
                c.getCreditoMembresiaPlazoMaxMeses(), c.diaPagoProductoCredito().name(),
                c.isCreditoPlazosTodosPlanes(), c.isCreditoPlazosTodosArticulos(),
                c.getCreditoPlanes().stream().map(MembresiaPlan::getId).collect(java.util.stream.Collectors.toSet()),
                c.getCreditoArticulos().stream().map(ArticuloInventario::getId).collect(java.util.stream.Collectors.toSet()),
                c.isApartadosPagoTarjeta(), c.getLimiteSucursales(), sucursalService.contarActivas(c.getId()),
                com.nexora.sport.dto.DatosTransferenciaDto.de(c));
    }
}
