package com.nexora.sport.service;

import com.nexora.sport.dto.MovimientoEfectivoDto;
import com.nexora.sport.dto.MovimientoEfectivoRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * Movimientos de efectivo del cajon que no son ventas ni pagos de membresia (homologado con
 * DemoPV#CashMovementService): dentro de un corte abierto (gasto, retiro, fondo, prestamo entre
 * cajas, aporte -- que genera un Reembolso -- y pago de reembolso) o con la caja cerrada (retiro,
 * fondo o gasto; un cajero, al recibir la caja, solo gasto o retiro). Los pagos de faltante
 * entran por FaltanteService; las devoluciones, al cancelar una venta o un pago de un turno ya
 * cerrado (CancelacionEnCaja).
 *
 * Regla central: una salida nunca puede sacar mas efectivo del que hay. Dentro de un corte, el
 * disponible es su efectivo esperado (CalculadoraCorte); con la caja cerrada, su entrega
 * pendiente. Un GASTO genera ademas su egreso en el libro de Caja (con la misma regla de
 * comprobante/aprobacion que un egreso manual).
 */
@Service
public class MovimientoEfectivoService {

    private static final NumberFormat MONEDA = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));
    private static final Set<String> COMPROBANTE_TIPOS = Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");
    private static final long COMPROBANTE_MAX = 8L * 1024 * 1024;

    private final CorteCajaRepository corteRepository;
    private final CajaRegistradoraRepository cajaRepository;
    private final MovimientoEfectivoRepository movimientoRepository;
    private final UsuarioRepository usuarioRepository;
    private final CalculadoraCorte calculadora;
    private final CajaService cajaService;
    private final FileStorageService fileStorageService;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;
    private final ReembolsoRepository reembolsoRepository;
    private final MailService mailService;
    private final DestinatariosReporteCajaService destinatariosService;

    public MovimientoEfectivoService(CorteCajaRepository corteRepository, CajaRegistradoraRepository cajaRepository,
                                     MovimientoEfectivoRepository movimientoRepository, UsuarioRepository usuarioRepository,
                                     CalculadoraCorte calculadora, CajaService cajaService,
                                     FileStorageService fileStorageService, TenantScope tenantScope,
                                     BloqueoFilas bloqueoFilas, ReembolsoRepository reembolsoRepository,
                                     MailService mailService, DestinatariosReporteCajaService destinatariosService) {
        this.mailService = mailService;
        this.destinatariosService = destinatariosService;
        this.bloqueoFilas = bloqueoFilas;
        this.reembolsoRepository = reembolsoRepository;
        this.corteRepository = corteRepository;
        this.cajaRepository = cajaRepository;
        this.movimientoRepository = movimientoRepository;
        this.usuarioRepository = usuarioRepository;
        this.calculadora = calculadora;
        this.cajaService = cajaService;
        this.fileStorageService = fileStorageService;
        this.tenantScope = tenantScope;
    }

    /**
     * Registra un movimiento dentro de un corte abierto. Lo puede hacer el dueño del corte o un
     * administrador de esa sucursal; los retiros, solo estos ultimos.
     */
    @Transactional
    public MovimientoEfectivo registrarEnCorte(Long corteId, MovimientoEfectivoRequest req, Usuario actor) {
        CorteCaja corte = java.util.Optional.of(bloqueoFilas.bloquear(CorteCaja.class, corteId, "Corte de caja no encontrado"))
                .orElseThrow(() -> new ResourceNotFoundException("Corte de caja no encontrado"));
        boolean propio = corte.getUsuario().getId().equals(actor.getId());
        boolean admin = esAdminDelCorte(corte, actor);
        if (!propio && !admin) throw new ResourceNotFoundException("Corte de caja no encontrado");
        if (corte.getEstado() != EstadoCorteCaja.ABIERTO) throw new IllegalStateException("El corte ya esta cerrado");

        TipoMovimientoEfectivo tipo = parseTipo(req.tipo());
        boolean ciego = corte.getCentro().isConteoCiego() && !admin;
        switch (tipo) {
            case PAGO_FALTANTE -> throw new IllegalStateException("Los pagos de faltantes se registran desde la pestaña Faltantes");
            // Una devolucion siempre va ligada a la venta o al pago que se cancela (ver
            // registrarDevolucion): capturarla a mano seria sacar efectivo sin nada detras.
            case DEVOLUCION -> throw new IllegalStateException("Las devoluciones se registran al cancelar la venta o el pago");
            case REEMBOLSO -> {
                if (req.reembolsoId() == null) throw new IllegalStateException("Elige el reembolso a pagar");
                return pagarReembolso(corte, req.reembolsoId(), req.comprobanteUrl(), actor, ciego);
            }
            case RETIRO -> {
                if (!admin) throw new IllegalStateException("Solo un administrador puede registrar retiros");
            }
            default -> { }
        }
        BigDecimal monto = requerirMonto(req.monto());
        if (tipo.isSalida()) asegurarDisponible(calculadora.efectivoEsperado(corte), monto, ciego);

        MovimientoEfectivo m = nuevo(corte.getCentro(), corte.getCajaRegistradora(), tipo, monto, actor);
        m.setCorteCaja(corte);
        aplicarDetalles(m, req, corte.getCentro().getId(), actor);
        m = movimientoRepository.save(m);

        if (tipo == TipoMovimientoEfectivo.APORTE) {
            // Alguien puso dinero de su bolsa: el centro se lo debe hasta que se le pague.
            Reembolso r = new Reembolso();
            r.setCentro(corte.getCentro());
            r.setPersona(m.getPersona());
            r.setMonto(monto);
            r.setMotivo(m.getConcepto());
            r.setCorteOrigen(corte);
            r = reembolsoRepository.save(r);
            m.setReembolsoId(r.getId());
            m = movimientoRepository.save(m);
        }

        if (tipo == TipoMovimientoEfectivo.GASTO) {
            Sucursal sucursal = corte.getCajaRegistradora() != null ? corte.getCajaRegistradora().getSucursal() : null;
            MovimientoFinanciero egreso = cajaService.registrarEgresoDeCorte(actor, corte.getCentro().getId(),
                    req.categoriaId(), monto, "Gasto de caja (corte #" + corte.getId() + "): " + m.getConcepto(),
                    m.getComprobanteUrl(), sucursal);
            m.setMovimientoFinancieroId(egreso.getId());
            m = movimientoRepository.save(m);
        }
        return m;
    }

    /**
     * Salida de efectivo por cancelar una venta o un pago de membresia de un turno ya cerrado: el
     * dinero sale fisicamente de la caja de quien lo devuelve, asi que baja SU efectivo esperado
     * -- nunca el del corte (ya cerrado) donde se cobro. (DemoPV#registerRefund.)
     *
     * @param corte corte abierto de quien devuelve (ya bloqueado o recien leido)
     * @throws IllegalStateException si la caja no tiene ese efectivo
     */
    @Transactional
    public MovimientoEfectivo registrarDevolucion(CorteCaja corte, BigDecimal monto, String concepto, Usuario actor,
                                                  Long ventaId, Long pagoMembresiaId) {
        if (monto == null || monto.signum() <= 0) throw new IllegalStateException("La devolución en efectivo debe ser mayor a cero");
        CorteCaja bloqueado = bloqueoFilas.bloquear(CorteCaja.class, corte.getId(), "Corte de caja no encontrado");
        if (bloqueado.getEstado() != EstadoCorteCaja.ABIERTO) throw new IllegalStateException("Tu corte ya está cerrado");
        boolean ciego = bloqueado.getCentro().isConteoCiego() && !esAdminDelCorte(bloqueado, actor);
        asegurarDisponible(calculadora.efectivoEsperado(bloqueado), monto, ciego);
        MovimientoEfectivo m = nuevo(bloqueado.getCentro(), bloqueado.getCajaRegistradora(), TipoMovimientoEfectivo.DEVOLUCION, monto, actor);
        m.setCorteCaja(bloqueado);
        m.setConcepto(truncar(concepto, 150));
        m.setVentaId(ventaId);
        m.setPagoMembresiaId(pagoMembresiaId);
        return movimientoRepository.save(m);
    }

    /** Paga un reembolso pendiente con efectivo de la caja de un corte abierto (ReembolsoService, origen CORTE). */
    @Transactional
    public MovimientoEfectivo pagarReembolsoDesdeCorte(Long corteId, Long reembolsoId, String comprobanteUrl, Usuario actor) {
        CorteCaja corte = bloqueoFilas.bloquear(CorteCaja.class, corteId, "Corte de caja no encontrado");
        boolean admin = esAdminDelCorte(corte, actor);
        if (!admin && !corte.getUsuario().getId().equals(actor.getId())) throw new ResourceNotFoundException("Corte de caja no encontrado");
        if (corte.getEstado() != EstadoCorteCaja.ABIERTO) throw new IllegalStateException("El corte elegido ya esta cerrado");
        return pagarReembolso(corte, reembolsoId, comprobanteUrl, actor, corte.getCentro().isConteoCiego() && !admin);
    }

    // Siempre por el monto completo: monto, persona y concepto salen del propio reembolso, nunca
    // de lo que mande el cliente.
    private MovimientoEfectivo pagarReembolso(CorteCaja corte, Long reembolsoId, String comprobanteUrl, Usuario actor,
                                              boolean ciego) {
        Reembolso r = java.util.Optional.of(bloqueoFilas.bloquear(Reembolso.class, reembolsoId, "Reembolso no encontrado"))
                .filter(x -> x.getCentro().getId().equals(corte.getCentro().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Reembolso no encontrado"));
        if (r.getEstado() != EstadoReembolso.PENDIENTE) throw new IllegalStateException("Este reembolso ya se pago");
        asegurarDisponible(calculadora.efectivoEsperado(corte), r.getMonto(), ciego);

        MovimientoEfectivo m = nuevo(corte.getCentro(), corte.getCajaRegistradora(), TipoMovimientoEfectivo.REEMBOLSO, r.getMonto(), actor);
        m.setCorteCaja(corte);
        m.setPersona(r.getPersona());
        String origen = r.getCorteOrigen() != null ? " (corte #" + r.getCorteOrigen().getId() + ")" : "";
        m.setConcepto(truncar("Reembolso a " + r.getPersona().getNombre() + origen, 150));
        m.setComprobanteUrl(RutaComprobante.normalizar(comprobanteUrl));
        m.setReembolsoId(r.getId());
        m = movimientoRepository.save(m);

        r.setEstado(EstadoReembolso.PAGADO);
        r.setPagadoEn(LocalDateTime.now());
        r.setPagoRegistradoPor(usuarioRepository.getReferenceById(actor.getId()));
        r.setOrigenPago(OrigenPagoReembolso.CORTE);
        r.setCortePago(corte);
        reembolsoRepository.save(r);
        return m;
    }

    /**
     * Movimiento de efectivo con la caja cerrada (entre turnos). Ajusta la entrega pendiente de la
     * caja; si el admin cuenta lo que queda (restanteContado), la entrega pasa a ser lo que conto,
     * verificada por el.
     *
     * Un administrador puede retirar, agregar efectivo o registrar un gasto. Un cajero (con
     * permiso de abrir caja) solo gastos y retiros, al recibir la caja: lo que quedo del dia
     * anterior y ya no esta. De esos se avisa por correo a los destinatarios del reporte de fin
     * de dia (DemoPV#registerOnClosedRegister).
     */
    @Transactional
    public MovimientoEfectivo registrarConCajaCerrada(Long cajaId, MovimientoEfectivoRequest req, Usuario actor) {
        CajaRegistradora caja = java.util.Optional.of(bloqueoFilas.bloquear(CajaRegistradora.class, cajaId, "Caja no encontrada"))
                .filter(c -> c.getCentro().getId().equals(tenantScope.scopeId(actor)))
                .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
        boolean admin = esAdminDeCaja(caja, actor);
        TipoMovimientoEfectivo tipo = parseTipo(req.tipo());
        if (!admin) {
            boolean puedeRecibir = com.nexora.sport.security.PermisoEvaluator.tiene(actor, Permiso.CAJA_ABRIR)
                    && (caja.getSucursal() == null || tenantScope.sucursalPermite(actor, caja.getSucursal().getId()));
            if (!puedeRecibir) throw new ResourceNotFoundException("Caja no encontrada");
            if (tipo != TipoMovimientoEfectivo.RETIRO && tipo != TipoMovimientoEfectivo.GASTO) {
                throw new IllegalStateException("Con la caja cerrada, un cajero solo puede registrar gastos y retiros");
            }
            if (CierreDiaCajaService.estaCerradaPorDia(caja)) {
                throw new IllegalStateException("La caja " + caja.getNombre() + " ya hizo su corte de fin de día");
            }
        }
        if (corteRepository.findFirstByCajaRegistradoraIdAndEstado(caja.getId(), EstadoCorteCaja.ABIERTO).isPresent()) {
            throw new IllegalStateException("La caja esta en uso: registra el movimiento dentro de su corte");
        }
        if (tipo != TipoMovimientoEfectivo.RETIRO && tipo != TipoMovimientoEfectivo.FONDO && tipo != TipoMovimientoEfectivo.GASTO) {
            throw new IllegalStateException("Con la caja cerrada solo se puede retirar, gastar o agregar efectivo");
        }
        BigDecimal monto = requerirMonto(req.monto());
        BigDecimal actual = caja.getMontoPendiente() != null ? caja.getMontoPendiente() : BigDecimal.ZERO;
        if (tipo.isSalida()) asegurarDisponible(actual, monto, false);
        BigDecimal restanteEsperado = tipo.isSalida() ? actual.subtract(monto) : actual.add(monto);
        BigDecimal restanteContado = admin ? req.restanteContado() : null;

        MovimientoEfectivo m = nuevo(caja.getCentro(), caja, tipo, monto, actor);
        aplicarDetalles(m, req, caja.getCentro().getId(), actor);
        m.setRestanteEsperado(restanteEsperado);
        m.setRestanteContado(restanteContado);
        m = movimientoRepository.save(m);

        if (tipo == TipoMovimientoEfectivo.GASTO) {
            MovimientoFinanciero egreso = cajaService.registrarEgresoDeCorte(actor, caja.getCentro().getId(),
                    req.categoriaId(), monto, "Gasto de caja (" + caja.getNombre() + ", caja cerrada): " + m.getConcepto(),
                    m.getComprobanteUrl(), caja.getSucursal());
            m.setMovimientoFinancieroId(egreso.getId());
            m = movimientoRepository.save(m);
        }

        if (restanteContado != null) {
            caja.setMontoPendiente(restanteContado);
            caja.setMetodoConteoPendiente(MetodoConteo.ADMIN_PRESENCIAL);
            caja.setContadoPendientePor(actor);
            caja.setContadoPendienteEn(LocalDateTime.now());
        } else {
            caja.setMontoPendiente(restanteEsperado);
        }
        cajaRepository.save(caja);
        if (!admin) avisarDestinatarios(caja, m, actor);
        return m;
    }

    /**
     * Avisa a los destinatarios del reporte de fin de dia de lo que registro un cajero al recibir
     * la caja. El correo sale asincrono: aqui se arma todo el texto (nada de entidades perezosas).
     */
    private void avisarDestinatarios(CajaRegistradora caja, MovimientoEfectivo m, Usuario actor) {
        Centro centro = caja.getCentro();
        boolean retiro = m.getTipo() == TipoMovimientoEfectivo.RETIRO;
        String detalle = retiro ? m.getDestino().describir(m.getDestinoOtro()) : m.getConcepto();
        String persona = m.getPersona() != null ? m.getPersona().getNombre() : actor.getNombre();
        String cuando = m.getOcurridoEn().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        String asunto = (retiro ? "Retiro" : "Gasto") + " antes de abrir " + caja.getNombre();
        String cuerpo = actor.getNombre() + " registró un " + (retiro ? "retiro" : "gasto") + " al recibir la caja "
                + caja.getNombre() + (caja.getSucursal() != null ? " (" + caja.getSucursal().getNombre() + ")" : "") + ".\n\n"
                + "Monto: " + MONEDA.format(m.getMonto()) + "\n"
                + (retiro ? "Destino: " : "Concepto: ") + detalle + "\n"
                + (retiro ? "Quién retiró: " : "Quién hizo el gasto: ") + persona + "\n"
                + "Fecha: " + cuando + "\n\n"
                + "Es efectivo que quedó del turno anterior y ya no estaba al abrir. Lo puedes revisar en Cortes de caja.";
        MailService.Remitente remitente = MailService.Remitente.de(centro);
        for (String email : destinatariosService.correos(centro)) {
            mailService.send(remitente, email, asunto, cuerpo);
        }
    }

    /** Sube la foto/PDF de un comprobante (ticket de gasto, evidencia de conteo...) y devuelve su ruta. */
    public String subirComprobante(MultipartFile archivo, Usuario actor) {
        return fileStorageService.guardar("cortes-comprobantes", tenantScope.scopeId(actor), archivo,
                COMPROBANTE_TIPOS, COMPROBANTE_MAX);
    }

    // ---------------------------------------------------------------- reglas de acceso
    /** Administrador (nivel ADMIN o superior) con alcance sobre la sucursal de la caja del corte. */
    boolean esAdminDelCorte(CorteCaja corte, Usuario actor) {
        if (!corte.getCentro().getId().equals(tenantScope.scopeId(actor))) return false;
        if (corte.getCajaRegistradora() != null) return esAdminDeCaja(corte.getCajaRegistradora(), actor);
        Long sucursalCajero = corte.getUsuario().getSucursal() != null ? corte.getUsuario().getSucursal().getId() : null;
        return tenantScope.isAdminOSuperior(actor) && tenantScope.sucursalPermite(actor, sucursalCajero);
    }

    boolean esAdminDeCaja(CajaRegistradora caja, Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) return false;
        return caja.getSucursal() == null || tenantScope.sucursalPermite(actor, caja.getSucursal().getId());
    }

    // ---------------------------------------------------------------- helpers
    private MovimientoEfectivo nuevo(Centro centro, CajaRegistradora caja, TipoMovimientoEfectivo tipo, BigDecimal monto,
                                     Usuario actor) {
        MovimientoEfectivo m = new MovimientoEfectivo();
        m.setCentro(centro);
        m.setCajaRegistradora(caja);
        m.setTipo(tipo);
        m.setMonto(monto);
        m.setRegistradoPor(usuarioRepository.getReferenceById(actor.getId()));
        m.setOcurridoEn(LocalDateTime.now());
        return m;
    }

    /** Concepto, persona, destino, referencia y comprobante, validando lo obligatorio de cada tipo. */
    private void aplicarDetalles(MovimientoEfectivo m, MovimientoEfectivoRequest req, Long centroId, Usuario actor) {
        String concepto = blankToNull(req.concepto());
        switch (m.getTipo()) {
            case GASTO -> {
                if (concepto == null) throw new IllegalStateException("Escribe el concepto del gasto");
                if (req.personaId() != null) m.setPersona(buscarPersona(req.personaId(), centroId, actor));
            }
            case RETIRO -> {
                aplicarDestino(m, req.destino(), req.destinoOtro());
                m.setPersona(req.personaId() != null ? buscarPersona(req.personaId(), centroId, actor)
                        : usuarioRepository.getReferenceById(actor.getId()));
            }
            case APORTE -> {
                if (req.personaId() == null) throw new IllegalStateException("Indica quién puso el dinero");
                if (concepto == null) throw new IllegalStateException("Escribe el motivo del aporte");
                m.setPersona(buscarPersona(req.personaId(), centroId, actor));
            }
            case PRESTAMO_SALIDA, PRESTAMO_ENTRADA -> {
                // Prestamo entre cajas: cada caja registra su lado por separado; aqui solo se anota la otra.
                if (req.cajaContraparteId() == null) throw new IllegalStateException("Elige la otra caja");
                CajaRegistradora otra = cajaRepository.findById(req.cajaContraparteId())
                        .filter(c -> c.getCentro().getId().equals(centroId))
                        .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
                if (m.getCajaRegistradora() != null && otra.getId().equals(m.getCajaRegistradora().getId())) {
                    throw new IllegalStateException("Elige una caja distinta a la tuya");
                }
                m.setCajaContraparte(otra);
                if (concepto == null) {
                    concepto = (m.getTipo() == TipoMovimientoEfectivo.PRESTAMO_SALIDA ? "Prestamo a " : "Prestamo de ") + otra.getNombre();
                }
            }
            default -> { /* FONDO: concepto opcional */ }
        }
        m.setConcepto(concepto);
        m.setReferencia(blankToNull(req.referencia()));
        m.setComprobanteUrl(RutaComprobante.normalizar(req.comprobanteUrl()));
    }

    /** Pone el destino de un retiro; "Otro" exige escribirlo. */
    void aplicarDestino(MovimientoEfectivo m, String destino, String otro) {
        if (destino == null || destino.isBlank()) throw new IllegalStateException("Indica el destino del dinero");
        DestinoRetiro d;
        try {
            d = DestinoRetiro.valueOf(destino);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Destino no valido");
        }
        String escrito = blankToNull(otro);
        if (d == DestinoRetiro.OTRO && escrito == null) throw new IllegalStateException("Escribe el destino del dinero");
        m.setDestino(d);
        m.setDestinoOtro(d == DestinoRetiro.OTRO ? truncar(escrito, 100) : null);
    }

    /**
     * Persona del mismo centro, un dueño que lo tiene como centro adicional, o el propio actor
     * (un SUPER_ADMIN no tiene centro propio).
     */
    Usuario buscarPersona(Long personaId, Long centroId, Usuario actor) {
        if (personaId.equals(actor.getId())) return usuarioRepository.getReferenceById(actor.getId());
        Usuario u = usuarioRepository.findById(personaId)
                .filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        boolean mismoCentro = u.getCentro() != null && u.getCentro().getId().equals(centroId);
        boolean duenoDelCentro = !mismoCentro && usuarioRepository.activosDelCentroConNivel(centroId, NivelJerarquia.SUPERVISOR)
                .stream().anyMatch(s -> s.getId().equals(personaId));
        if (!mismoCentro && !duenoDelCentro) throw new ResourceNotFoundException("Usuario no encontrado");
        return u;
    }

    private static TipoMovimientoEfectivo parseTipo(String tipo) {
        try {
            return TipoMovimientoEfectivo.valueOf(tipo);
        } catch (Exception e) {
            throw new IllegalArgumentException("Tipo de movimiento no valido");
        }
    }

    private static BigDecimal requerirMonto(BigDecimal monto) {
        if (monto == null || monto.signum() <= 0) throw new IllegalStateException("Captura un monto mayor a cero");
        return monto;
    }

    /** Con conteo ciego el mensaje no dice cuanto hay: revelaria el efectivo esperado. */
    private static void asegurarDisponible(BigDecimal disponible, BigDecimal monto, boolean ciego) {
        if (monto.compareTo(disponible) > 0) {
            throw new IllegalStateException(ciego
                    ? "No hay suficiente efectivo en caja para esta salida."
                    : "Solo hay " + MONEDA.format(disponible.max(BigDecimal.ZERO)) + " en caja. No se puede sacar mas efectivo del que hay.");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String truncar(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Registra el movimiento y lo mapea a DTO DENTRO de la misma transaccion. Con
     * spring.jpa.open-in-view=false, si el controlador llamara a toDto() despues de que
     * el metodo @Transactional retorna, los proxies lazy (registradoPor/persona creados con
     * getReferenceById) ya no tendrian sesion y reventarian con LazyInitializationException. */
    @Transactional
    public MovimientoEfectivoDto registrarEnCorteDto(Long corteId, MovimientoEfectivoRequest req, Usuario actor) {
        return toDto(registrarEnCorte(corteId, req, actor));
    }

    @Transactional
    public MovimientoEfectivoDto registrarConCajaCerradaDto(Long cajaId, MovimientoEfectivoRequest req, Usuario actor) {
        return toDto(registrarConCajaCerrada(cajaId, req, actor));
    }

    public MovimientoEfectivoDto toDto(MovimientoEfectivo m) {
        return new MovimientoEfectivoDto(
                m.getId(), m.getTipo().name(), m.getTipo().isSalida(), m.getMonto(), m.getConcepto(),
                m.getPersona() != null ? m.getPersona().getId() : null,
                m.getPersona() != null ? m.getPersona().getNombre() : null,
                m.getDestino() != null ? m.getDestino().name() : null,
                m.getReferencia(), m.getComprobanteUrl(),
                m.getCajaContraparte() != null ? m.getCajaContraparte().getNombre() : null,
                m.getCorteCaja() != null ? m.getCorteCaja().getId() : null,
                m.getRegistradoPor() != null ? m.getRegistradoPor().getNombre() : null,
                m.getCreatedAt(), m.getOcurridoEn(), m.isRegistradoDespues(),
                m.getRestanteEsperado(), m.getRestanteContado(), m.getMovimientoFinancieroId(),
                m.getDestinoOtro(), m.getVentaId(), m.getPagoMembresiaId(),
                m.getRegistradoPor() != null ? m.getRegistradoPor().getId() : null);
    }
}
