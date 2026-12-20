package com.nexora.sport.service;

import com.nexora.sport.dto.*;
import com.nexora.sport.exception.DiferenciaGrandeException;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Ciclo de vida de los cortes de caja (homologado con DemoPV#CashCutService): recepcion de la
 * caja al abrir, resumen en vivo, cierre con arqueo (manual, forzado por un administrador o
 * automatico) y entrega de lo contado al siguiente turno.
 *
 * Un corte es el turno de un cajero sobre una CajaRegistradora. Cada usuario tiene a lo mas un
 * corte abierto, y cada caja tambien. Al abrir, el cajero recibe lo que dejo el corte anterior
 * de esa caja (mas/menos lo que un administrador haya movido con la caja cerrada), lo cuenta y
 * da su de acuerdo; si no coincide queda una diferencia de entrega. Al cerrar, lo contado se
 * compara contra el esperado (CalculadoraCorte: incluye ventas Y pagos de membresia en
 * efectivo) y queda en la caja para el siguiente turno.
 */
@Service
public class CorteCajaService {

    private static final Logger log = LoggerFactory.getLogger(CorteCajaService.class);
    private static final NumberFormat MONEDA = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));

    private final CorteCajaRepository corteRepository;
    private final CajaRegistradoraRepository cajaRepository;
    private final MovimientoEfectivoRepository movimientoRepository;
    private final CentroRepository centroRepository;
    private final UsuarioRepository usuarioRepository;
    private final CalculadoraCorte calculadora;
    private final MovimientoEfectivoService movimientoService;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;
    private final FaltanteRepository faltanteRepository;
    private final CierreDiaCajaService cierreDiaService;
    private final VentaRepository ventaRepository;
    private final PagoMembresiaRepository pagoMembresiaRepository;
    private final ReporteFinDiaService reporteFinDiaService;

    public CorteCajaService(CorteCajaRepository corteRepository, CajaRegistradoraRepository cajaRepository,
                            MovimientoEfectivoRepository movimientoRepository, CentroRepository centroRepository,
                            UsuarioRepository usuarioRepository, CalculadoraCorte calculadora,
                            MovimientoEfectivoService movimientoService, TenantScope tenantScope,
                            BloqueoFilas bloqueoFilas, FaltanteRepository faltanteRepository,
                            CierreDiaCajaService cierreDiaService, VentaRepository ventaRepository,
                            PagoMembresiaRepository pagoMembresiaRepository, ReporteFinDiaService reporteFinDiaService) {
        this.reporteFinDiaService = reporteFinDiaService;
        this.ventaRepository = ventaRepository;
        this.pagoMembresiaRepository = pagoMembresiaRepository;
        this.bloqueoFilas = bloqueoFilas;
        this.faltanteRepository = faltanteRepository;
        this.cierreDiaService = cierreDiaService;
        this.corteRepository = corteRepository;
        this.cajaRepository = cajaRepository;
        this.movimientoRepository = movimientoRepository;
        this.centroRepository = centroRepository;
        this.usuarioRepository = usuarioRepository;
        this.calculadora = calculadora;
        this.movimientoService = movimientoService;
        this.tenantScope = tenantScope;
    }

    @Transactional(readOnly = true)
    public CorteCajaDto abierto(Usuario actor) {
        // Scope al centro activo: un SUPER_ADMIN/Supervisor multi-centro puede tener su corte abierto
        // en OTRO centro distinto al que esta viendo. Si lo devolvieramos sin filtrar, el resumen y los
        // movimientos (que validan el centro activo en buscarEnAlcance) responderian 404 "Corte de caja
        // no encontrado" al cargar "Mi caja". Solo cuenta como "tu caja" el corte del centro que ves.
        return corteRepository.findFirstByUsuarioIdAndEstadoAndCentroId(actor.getId(), EstadoCorteCaja.ABIERTO, tenantScope.scopeId(actor))
                .map(this::toDto).orElse(null);
    }

    /** Visibilidad en 3 niveles (seccion 32 del encargo):
     *  - Dueno/SUPER_ADMIN: todo el centro, con filtros libres (cajero, sucursal, fechas, estado).
     *  - Encargado/Administrador: solo los cortes de SU(S) sucursal(es) (la de la caja).
     *  - Operativo: solo SUS PROPIOS cortes. */
    @Transactional(readOnly = true)
    public PageResponse<CorteCajaDto> listar(Usuario actor, LocalDate desde, LocalDate hasta, String estado,
                                              Long usuarioId, Long sucursalIdFiltro, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        LocalDateTime desdeFecha = desde != null ? desde.atStartOfDay() : null;
        LocalDateTime hastaFecha = hasta != null ? hasta.plusDays(1).atStartOfDay() : null;
        EstadoCorteCaja estadoEnum = (estado != null && !estado.isBlank()) ? EstadoCorteCaja.valueOf(estado) : null;
        java.util.Set<Long> sucursalesAutorizadas = null;
        Long sucursalId = null;
        Long usuarioIdEfectivo = usuarioId;
        if (tenantScope.isSupervisorOSuperior(actor)) {
            sucursalId = sucursalIdFiltro;
        } else if (tenantScope.isAdminOSuperior(actor)) {
            sucursalesAutorizadas = tenantScope.sucursalesPermitidas(actor);
        } else {
            usuarioIdEfectivo = actor.getId();
        }
        return PageResponse.of(
                corteRepository.buscar(centroId, desdeFecha, hastaFecha, estadoEnum, usuarioIdEfectivo, sucursalesAutorizadas, sucursalId, pageable),
                this::toDto);
    }

    @Transactional(readOnly = true)
    public List<CajeroDto> cajeros(Usuario actor) {
        return corteRepository.cajerosDelCentro(tenantScope.scopeId(actor)).stream()
                .map(u -> new CajeroDto(u.getId(), u.getNombre())).toList();
    }

    public CorteCaja buscar(Long id) {
        return corteRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Corte de caja no encontrado"));
    }

    /** Mismas 3 reglas que listar(): nunca deja ver el detalle de un corte ajeno adivinando el id. */
    public CorteCaja buscarEnAlcance(Usuario actor, Long id) {
        CorteCaja corte = buscar(id);
        if (!corte.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Corte de caja no encontrado");
        }
        if (tenantScope.isSupervisorOSuperior(actor)) return corte;
        if (tenantScope.isAdminOSuperior(actor)) {
            if (!tenantScope.sucursalPermite(actor, sucursalDelCorte(corte))) {
                throw new ResourceNotFoundException("Corte de caja no encontrado");
            }
            return corte;
        }
        if (!corte.getUsuario().getId().equals(actor.getId())) {
            throw new ResourceNotFoundException("Corte de caja no encontrado");
        }
        return corte;
    }

    private static Long sucursalDelCorte(CorteCaja corte) {
        if (corte.getCajaRegistradora() != null && corte.getCajaRegistradora().getSucursal() != null) {
            return corte.getCajaRegistradora().getSucursal().getId();
        }
        return corte.getUsuario().getSucursal() != null ? corte.getUsuario().getSucursal().getId() : null;
    }

    @Transactional(readOnly = true)
    public CorteCajaDto obtener(Usuario actor, Long id) {
        return toDto(buscarEnAlcance(actor, id));
    }

    // ------------------------------------------------------------- apertura: recibir la caja
    /**
     * Abre un corte RECIBIENDO una caja: el fondo inicial es lo que el cajero conto, y se compara
     * contra lo que debia recibir (la entrega pendiente de la caja). Si no coincide queda
     * estadoEntrega=DIFERENCIA (nota obligatoria); el corte se abre de todas formas con lo
     * contado, porque es lo que de verdad hay en la caja.
     */
    @Transactional
    public CorteCajaDto abrir(Usuario actor, AbrirCorteRequest request) {
        Long centroId = tenantScope.scopeId(actor);
        if (corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO).isPresent()) {
            throw new IllegalStateException("Ya tienes un corte de caja abierto. Cierralo antes de abrir otro.");
        }
        if (!tenantScope.isAdminOSuperior(actor)) {
            LocalDateTime inicioDia = LocalDate.now().atStartOfDay();
            if (corteRepository.existsByUsuarioIdAndAbiertoEnBetween(actor.getId(), inicioDia, inicioDia.plusDays(1))) {
                throw new IllegalStateException("Ya abriste un corte de caja hoy. Solo Dueno/Administrador puede abrir varios el mismo dia.");
            }
        }
        CajaRegistradora caja = java.util.Optional.of(bloqueoFilas.bloquear(CajaRegistradora.class, request.cajaRegistradoraId(), "Caja no encontrada"))
                .filter(c -> c.getCentro().getId().equals(centroId))
                .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
        if (caja.getSucursal() != null && !tenantScope.sucursalPermite(actor, caja.getSucursal().getId())) {
            throw new IllegalStateException("La caja " + caja.getNombre() + " es de otra sucursal");
        }
        if (!caja.isActivo()) throw new IllegalStateException("La caja " + caja.getNombre() + " esta desactivada");
        // Tras su corte de fin de dia, la caja solo la vuelve a abrir el mismo dia un administrador
        // (el cajero espera al cierre programado o al dia siguiente).
        if (CierreDiaCajaService.estaCerradaPorDia(caja) && !movimientoService.esAdminDeCaja(caja, actor)) {
            throw new IllegalStateException("La caja " + caja.getNombre() + " ya hizo su corte de fin de dia. "
                    + "Solo un administrador puede volver a abrirla hoy.");
        }
        caja.setFinDia(false); // si se reabrio por cambio de dia, se limpia
        corteRepository.findFirstByCajaRegistradoraIdAndEstado(caja.getId(), EstadoCorteCaja.ABIERTO).ifPresent(c -> {
            throw new IllegalStateException("La caja " + caja.getNombre() + " ya esta en uso por " + c.getUsuario().getNombre());
        });
        if (!Boolean.TRUE.equals(request.deAcuerdo())) {
            throw new IllegalStateException("Confirma que contaste el efectivo y estas de acuerdo");
        }

        BigDecimal esperado = caja.getMontoPendiente(); // null = la caja no tiene entrega previa
        BigDecimal contado = request.montoContado();
        String nota = blankToNull(request.nota());
        EstadoDiferencia estado = EstadoDiferencia.NINGUNA;
        BigDecimal diferencia = null;
        boolean confirmado = Boolean.TRUE.equals(request.confirmacionDiferenciaGrande());
        if (esperado != null && esperado.signum() == 0) {
            // La caja se entrega vacia: lo que cuente es un fondo nuevo, no una diferencia.
            if (contado.signum() > 0 && !confirmado) {
                throw new DiferenciaGrandeException("La caja se entrega vacia. Vuelve a escribir el fondo con el que empiezas para confirmarlo.");
            }
        } else if (esperado != null) {
            if (ReglasConteo.esIrrazonable(esperado, contado)) {
                throw new IllegalStateException("El monto contado no es razonable para lo que debias recibir ("
                        + MONEDA.format(esperado) + "). Revisa que no sobren digitos.");
            }
            if (ReglasConteo.esDiferenciaGrande(esperado, contado) && !confirmado) {
                throw new DiferenciaGrandeException("La diferencia con lo que debias recibir es muy grande. Vuelve a escribir el monto para confirmarlo.");
            }
            diferencia = contado.subtract(esperado);
            estado = diferencia.signum() == 0 ? EstadoDiferencia.OK : EstadoDiferencia.DIFERENCIA;
            if (estado == EstadoDiferencia.DIFERENCIA && nota == null) {
                throw new IllegalStateException("Lo que contaste no coincide con lo que debias recibir: escribe una nota");
            }
        }

        CorteCaja corte = new CorteCaja();
        corte.setCentro(centroRepository.getReferenceById(centroId));
        // getReferenceById (no el actor detached de @AuthenticationPrincipal): toDto lee asociaciones lazy.
        corte.setUsuario(usuarioRepository.getReferenceById(actor.getId()));
        corte.setCajaRegistradora(caja);
        corte.setMontoInicial(contado);
        corte.setCorteAnterior(caja.getUltimoCorte());
        corte.setMontoInicialEsperado(esperado);
        corte.setMetodoConteoRecibido(caja.getMetodoConteoPendiente());
        corte.setNotaRecepcion(nota);
        corte.setEstadoEntrega(estado);
        corte.setDiferenciaEntrega(diferencia);
        CorteCaja guardado = corteRepository.save(corte);

        // Los movimientos con la caja cerrada quedan como "los que vio este corte al recibir".
        for (MovimientoEfectivo m : movimientoRepository
                .findByCajaRegistradoraIdAndCorteCajaIsNullAndRecibidoPorCorteIsNullOrderByCreatedAtAsc(caja.getId())) {
            m.setRecibidoPorCorte(guardado);
            movimientoRepository.save(m);
        }
        // Mientras hay un corte abierto, la caja no tiene entrega pendiente.
        caja.setMontoPendiente(null);
        caja.setMetodoConteoPendiente(null);
        caja.setContadoPendientePor(null);
        caja.setContadoPendienteEn(null);
        cajaRepository.save(caja);
        return toDto(guardado);
    }

    // ------------------------------------------------------------- resumen
    /** Resumen en vivo. Con conteo ciego y el corte abierto, un cajero no ve su esperado. */
    @Transactional(readOnly = true)
    public CorteCajaResumenDto resumen(Usuario actor, Long id) {
        CorteCaja corte = buscarEnAlcance(actor, id);
        CorteCajaResumenDto r = calculadora.resumir(corte);
        if (corte.getEstado() == EstadoCorteCaja.ABIERTO && esCiegoPara(corte, actor)) {
            return CalculadoraCorte.ocultarParaConteoCiego(r);
        }
        return r;
    }

    private boolean esCiegoPara(CorteCaja corte, Usuario actor) {
        return corte.getCentro().isConteoCiego() && !movimientoService.esAdminDelCorte(corte, actor);
    }

    @Transactional(readOnly = true)
    public List<MovimientoEfectivoDto> movimientos(Usuario actor, Long id) {
        buscarEnAlcance(actor, id);
        return movimientoRepository.findByCorteCajaIdOrderByCreatedAtAsc(id).stream().map(movimientoService::toDto).toList();
    }

    /**
     * Ventas y pagos de membresia cancelados del turno, con quien los cancelo (DemoPV#cancelledSales
     * y #nonCashRefunds): los cobrados en este corte, y los de tarjeta o transferencia de otros
     * turnos que su cajero cancelo mientras estaba abierto. Lo cancelado en efectivo de otros
     * turnos no va aqui: es una DEVOLUCION en los movimientos.
     */
    @Transactional(readOnly = true)
    public List<CancelacionCorteDto> cancelaciones(Usuario actor, Long id) {
        CorteCaja corte = buscarEnAlcance(actor, id);
        Long cajeroId = corte.getUsuario().getId();
        List<CancelacionCorteDto> lista = new java.util.ArrayList<>();
        for (Venta v : ventaRepository.findByCorteCajaId(id)) {
            if (v.getEstado() == EstadoVenta.CANCELADA) lista.add(cancelacionDeVenta(v, cajeroId, false));
        }
        for (PagoMembresia p : pagoMembresiaRepository.findByCorteCajaIdAndEstadoOrderByCanceladoEnAsc(id, EstadoPago.CANCELADO)) {
            lista.add(cancelacionDePago(p, cajeroId, false));
        }
        LocalDateTime hasta = corte.getCerradoEn() != null ? corte.getCerradoEn() : LocalDateTime.now();
        // Solo las de turnos que ya estaban cerrados al cancelar: si seguia abierto, el cobro
        // simplemente dejo de contar en ESE turno y ahi aparece.
        for (Venta v : ventaRepository.canceladasNoEfectivoEnTurno(cajeroId, id, corte.getAbiertoEn(), hasta)) {
            if (CorteCaja.cerradoAntesDe(v.getCorteCaja(), v.getCanceladaEn())) lista.add(cancelacionDeVenta(v, cajeroId, true));
        }
        for (PagoMembresia p : pagoMembresiaRepository.canceladosNoEfectivoEnTurno(cajeroId, id, corte.getAbiertoEn(), hasta)) {
            if (CorteCaja.cerradoAntesDe(p.getCorteCaja(), p.getCanceladoEn())) lista.add(cancelacionDePago(p, cajeroId, true));
        }
        lista.sort(java.util.Comparator.comparing(CancelacionCorteDto::canceladaEn,
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        return lista;
    }

    /**
     * Productos de una venta cancelada que aparece en este corte: cobrada en el, devuelta desde el
     * (DEVOLUCION) o informada en el (tarjeta/transferencia de otro turno). Si no, no se muestra.
     */
    @Transactional(readOnly = true)
    public List<ProductoCancelacionDto> productosCancelados(Usuario actor, Long corteId, Long ventaId) {
        CorteCaja corte = buscarEnAlcance(actor, corteId);
        Venta v = ventaRepository.findById(ventaId).orElseThrow(() -> new ResourceNotFoundException("Venta no encontrada"));
        boolean ligada = (v.getCorteCaja() != null && v.getCorteCaja().getId().equals(corteId))
                || movimientoRepository.findByCorteCajaIdOrderByCreatedAtAsc(corteId).stream().anyMatch(m -> ventaId.equals(m.getVentaId()))
                || cancelaciones(actor, corteId).stream().anyMatch(c -> "VENTA".equals(c.tipo()) && c.id().equals(ventaId));
        if (!ligada || !v.getCentro().getId().equals(corte.getCentro().getId())) {
            throw new ResourceNotFoundException("Venta no encontrada");
        }
        return v.getItems().stream()
                .map(i -> new ProductoCancelacionDto(i.getArticuloNombre(), i.getCantidad(), i.getPrecioUnitario(), i.getSubtotal()))
                .toList();
    }

    private static CancelacionCorteDto cancelacionDeVenta(Venta v, Long cajeroId, boolean deOtroTurno) {
        Usuario por = v.getCanceladaPor();
        String cliente = v.getClienteNombre() != null && !v.getClienteNombre().isBlank() ? " · " + v.getClienteNombre() : "";
        return new CancelacionCorteDto("VENTA", v.getId(), "Venta #" + v.getId() + cliente, v.getTotal(), v.getMetodoPago().name(),
                v.getCreatedAt(), v.getCanceladaEn(), por != null ? por.getNombre() : null,
                por != null && !por.getId().equals(cajeroId), deOtroTurno,
                v.getCorteCaja() != null ? v.getCorteCaja().getId() : null);
    }

    private static CancelacionCorteDto cancelacionDePago(PagoMembresia p, Long cajeroId, boolean deOtroTurno) {
        Usuario por = p.getCanceladoPor();
        Membresia m = p.getMembresia();
        String plan = m.getPlanNombreSnapshot() != null ? " · " + m.getPlanNombreSnapshot() : "";
        return new CancelacionCorteDto("MEMBRESIA", p.getId(), "Membresía de " + m.getAlumno().getNombre() + plan, p.getMonto(),
                p.getMetodoPago().name(), p.getCreatedAt(), p.getCanceladoEn(), por != null ? por.getNombre() : null,
                por != null && !por.getId().equals(cajeroId), deOtroTurno,
                p.getCorteCaja() != null ? p.getCorteCaja().getId() : null);
    }

    @Transactional(readOnly = true)
    public List<MovimientoEfectivoDto> movimientosRecibidos(Usuario actor, Long id) {
        buscarEnAlcance(actor, id);
        return movimientoRepository.findByRecibidoPorCorteIdOrderByCreatedAtAsc(id).stream().map(movimientoService::toDto).toList();
    }

    // ------------------------------------------------------------- cierre
    /**
     * Cierra un corte con arqueo: montoContado es el efectivo que hay de verdad, y queda en la
     * caja para el siguiente turno. Si no cuadra, la nota es obligatoria (salvo conteo ciego,
     * donde el cajero no sabe si cuadro). Lo cierra su cajero (CAJERO) o un administrador
     * presente (ADMIN_PRESENCIAL).
     */
    @Transactional
    public CorteCajaDto cerrar(Long id, Usuario actor, CerrarCorteRequest request) {
        buscarEnAlcance(actor, id);
        CorteCaja corte = bloqueoFilas.bloquear(CorteCaja.class, id, "Corte de caja no encontrado");
        asegurarAbierto(corte);
        boolean propio = corte.getUsuario().getId().equals(actor.getId());
        if (!propio && !movimientoService.esAdminDelCorte(corte, actor)) {
            throw new IllegalStateException("Solo quien abrio este corte (o un administrador) puede cerrarlo");
        }
        CorteCajaResumenDto resumen = calculadora.resumir(corte);
        BigDecimal esperado = resumen.efectivoEsperado();
        BigDecimal contado = request.montoContado();
        String notas = blankToNull(request.notas());
        boolean ciego = esCiegoPara(corte, actor);
        if (ReglasConteo.esIrrazonable(esperado, contado)) {
            throw new IllegalStateException(ciego
                    ? "El monto contado no es razonable para esta caja. Revisa que no sobren digitos."
                    : "El monto contado no es razonable: el efectivo esperado es " + MONEDA.format(esperado) + ". Revisa que no sobren digitos.");
        }
        if (ReglasConteo.esDiferenciaGrande(esperado, contado) && !Boolean.TRUE.equals(request.confirmacionDiferenciaGrande())) {
            throw new DiferenciaGrandeException(ciego
                    ? "El monto es muy distinto a lo esperado. Vuelve a escribirlo para confirmarlo."
                    : "La diferencia con el efectivo esperado es muy grande. Vuelve a escribir el monto para confirmarlo.");
        }
        if (!ciego && contado.compareTo(esperado) != 0 && notas == null) {
            throw new IllegalStateException("El efectivo contado no cuadra con el esperado: escribe una nota");
        }
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());
        cerrarInterno(corte, resumen, contado, propio ? MetodoConteo.CAJERO : MetodoConteo.ADMIN_PRESENCIAL,
                actorRef, null, notas, actorRef);
        return toDto(corte);
    }

    /**
     * Cierre forzado por un administrador (el cajero se fue sin cerrar), indicando como se conto:
     * en persona, reportado a distancia por el cajero (queda a su nombre), o sin contar.
     */
    @Transactional
    public CorteCajaDto forzarCierre(Long id, Usuario actor, ForzarCierreCorteRequest request) {
        buscarEnAlcance(actor, id);
        CorteCaja corte = bloqueoFilas.bloquear(CorteCaja.class, id, "Corte de caja no encontrado");
        if (!movimientoService.esAdminDelCorte(corte, actor)) {
            throw new IllegalStateException("Solo un administrador puede forzar el cierre de un corte");
        }
        asegurarAbierto(corte);
        CorteCajaResumenDto resumen = calculadora.resumir(corte);
        MetodoConteo metodo;
        try {
            metodo = MetodoConteo.valueOf(request.metodoConteo());
        } catch (Exception e) {
            throw new IllegalArgumentException("Metodo de conteo no valido");
        }
        BigDecimal contado = null;
        Usuario contadoPor = null;
        String evidencia = null;
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());
        switch (metodo) {
            case ADMIN_PRESENCIAL -> {
                contado = requerirContado(request.montoContado());
                contadoPor = actorRef;
            }
            case REPORTADO_REMOTO -> {
                contado = requerirContado(request.montoContado());
                if (request.reportadoPorId() == null) throw new IllegalStateException("Indica quien reporto el conteo");
                contadoPor = movimientoService.buscarPersona(request.reportadoPorId(), corte.getCentro().getId(), actor);
                evidencia = blankToNull(request.evidenciaUrl());
            }
            case NO_CONTADO -> { /* se entrega el esperado */ }
            default -> throw new IllegalArgumentException("Metodo de conteo no valido para un cierre forzado");
        }
        if (contado != null && ReglasConteo.esIrrazonable(resumen.efectivoEsperado(), contado)) {
            throw new IllegalStateException("El monto contado no es razonable: el efectivo esperado es "
                    + MONEDA.format(resumen.efectivoEsperado()) + ". Revisa que no sobren digitos.");
        }
        String notas = truncar("Cierre forzado por " + actor.getNombre() + ": " + request.motivo().trim(), 300);
        cerrarInterno(corte, resumen, contado, metodo, contadoPor, evidencia, notas, actorRef);
        return toDto(corte);
    }

    public static final String NOTA_CIERRE_AUTOMATICO = "Cerrado automaticamente por el sistema (quedo abierto fuera de horario).";

    /** Cierre automatico (job programado): nadie conto, se entrega el esperado (NO_CONTADO) y
     * cerradoPor queda null a proposito -- marcador de "lo cerro el sistema". */
    @Transactional
    public void autoCerrar(CorteCaja corte) {
        CorteCaja c = bloqueoFilas.bloquear(CorteCaja.class, corte.getId(), "Corte de caja no encontrado");
        if (c.getEstado() != EstadoCorteCaja.ABIERTO) return;
        cerrarInterno(c, calculadora.resumir(c), null, MetodoConteo.NO_CONTADO, null, null, NOTA_CIERRE_AUTOMATICO, null);
    }

    /** Lo llama CorteCajaAutoCloseJob cada minuto: por cada centro con hora de cierre automatico,
     * si le toca (HorarioCierreCaja#leToca: llego su hora, no ha corrido desde entonces y no se
     * paso la ventana para ponerse al dia), cierra sus cortes abiertos y manda el fin de dia de
     * las cajas que no lo hicieron. La ultima corrida se guarda en el centro: un reinicio del
     * servidor no la repite. */
    @Transactional
    public void ejecutarCierreAutomatico() {
        LocalDateTime ahora = LocalDateTime.now();
        for (Centro candidato : centroRepository.findByActivoTrueAndHoraCierreAutomaticoCorteIsNotNull()) {
            boolean sinMarca = candidato.getUltimoCierreAutomaticoEn() == null;
            if (!sinMarca && !HorarioCierreCaja.leToca(candidato.getHoraCierreAutomaticoCorte(), candidato.getUltimoCierreAutomaticoEn(), ahora)) continue;
            // Con el centro bloqueado se vuelve a revisar y se marca: dos servidores (o dos pasadas)
            // nunca lo corren doble. Se marca antes de cerrar: si algo falla a medias, no se repite.
            Centro centro = bloqueoFilas.bloquear(Centro.class, candidato.getId(), "Centro no encontrado");
            if (centro.getUltimoCierreAutomaticoEn() == null) {
                // Centro que ya tenia hora antes de que la ultima corrida se guardara: en esta pasada
                // solo se marca (sin cerrar nada), asi un deploy justo despues de su hora no repite
                // el cierre que ya hizo la version anterior. Desde aqui corre a su hora normal.
                centro.setUltimoCierreAutomaticoEn(ahora);
                centroRepository.save(centro);
                continue;
            }
            if (!HorarioCierreCaja.leToca(centro.getHoraCierreAutomaticoCorte(), centro.getUltimoCierreAutomaticoEn(), ahora)) continue;
            centro.setUltimoCierreAutomaticoEn(ahora);
            centroRepository.save(centro);
            LocalDateTime toca = HorarioCierreCaja.ultimaOcurrencia(centro.getHoraCierreAutomaticoCorte(), ahora);
            log.info("Cierre automatico del centro {} (hora {})", centro.getNombre(), centro.getHoraCierreAutomaticoCorte());
            for (CorteCaja corte : corteRepository.findByCentroIdAndEstado(centro.getId(), EstadoCorteCaja.ABIERTO)) {
                try {
                    autoCerrar(corte);
                } catch (Exception e) {
                    log.error("Fallo el cierre automatico del corte {} (centro {}): {}", corte.getId(), centro.getId(), e.getMessage(), e);
                }
            }
            // Reporta el dia de negocio de la hora que toco: un cierre de madrugada (antes de las
            // 4:00 a. m.), o uno de las 23:00 que se pone al dia pasada la medianoche, reporta el dia
            // ANTERIOR. El techo (ahora) deja fuera cualquier corte ya del dia nuevo.
            LocalDateTime hasta = LocalDateTime.now();
            // Reporta las cajas que no hicieron su corte de fin de dia y las reabre para manana.
            try {
                cierreDiaService.finDiaProgramado(centro, HorarioCierreCaja.inicioDiaNegocio(toca), hasta);
            } catch (RuntimeException e) {
                log.error("Fallo el fin de dia programado del centro {}: {}", centro.getId(), e.getMessage(), e);
            }
        }
    }

    // ------------------------------------------------------------- fin de dia (fase 3)
    /**
     * Corte de fin de dia: el mismo cierre con arqueo que un traspaso, pero ademas manda el
     * reporte de los cortes del dia de esa caja (un correo, un Excel) a los destinatarios del
     * centro y la bloquea hasta el dia siguiente. Lo contado se queda en la caja.
     */
    @Transactional
    public CorteCajaDto finDeDia(Long id, Usuario actor, CerrarCorteRequest request) {
        CorteCajaDto cerrado = cerrar(id, actor, request);
        if (cerrado.cajaId() != null) cierreDiaService.terminarDia(cerrado.cajaId());
        return cerrado;
    }

    /**
     * Excel del reporte de fin de dia en el que va este corte. Solo el dueño del centro
     * (SUPERVISOR) o el SUPER_ADMIN: trae lo que ingreso en el dia, y eso no lo ve un encargado.
     */
    @Transactional(readOnly = true)
    public ReporteFinDiaService.Archivo excelFinDia(Usuario actor, Long id) {
        if (!tenantScope.isSupervisorOSuperior(actor)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Solo el dueño del centro o el super admin pueden descargar el reporte de fin de día");
        }
        return reporteFinDiaService.excel(buscarEnAlcance(actor, id));
    }

    /**
     * Reenvia el reporte de fin de dia de este corte a todos sus destinatarios (administradores:
     * encargado, dueño o SUPER_ADMIN). No lanza error si el correo falla: el corte vuelve con
     * el estado y el error del reporte para que la pantalla lo muestre.
     */
    @Transactional
    public CorteCajaDto reenviarFinDia(Usuario actor, Long id) {
        if (!tenantScope.isAdminOSuperior(actor)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Solo un administrador puede reenviar el reporte de fin de día");
        }
        CorteCaja corte = buscarEnAlcance(actor, id);
        reporteFinDiaService.reenviar(corte);
        return toDto(corte);
    }

    // ------------------------------------------------------------- diferencias (fase 2)
    @Transactional(readOnly = true)
    public long contarArqueosSinResolver(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) return 0;
        return corteRepository.contarArqueosSinResolver(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor));
    }

    /**
     * Resuelve la diferencia del arqueo de cierre. La diferencia nunca se borra: queda RESUELTA
     * con su causa, quien y cuando. Se resuelve sobre la diferencia efectiva y solo despues de la
     * de recepcion, porque el arqueo depende de ese conteo.
     *  - FALTANTE: se genera un Faltante a cargo del responsable.
     *  - SOBRANTE: solo queda registrado (el dinero ya esta en la caja).
     *  - ERROR_CONTEO: si la caja sigue cerrada y este fue su ultimo corte, se corrige su entrega pendiente.
     */
    @Transactional
    public CorteCajaDto resolverArqueo(Long id, Usuario actor, ResolverArqueoRequest req) {
        buscarEnAlcance(actor, id);
        CorteCaja corte = bloqueoFilas.bloquear(CorteCaja.class, id, "Corte de caja no encontrado");
        if (!movimientoService.esAdminDelCorte(corte, actor)) {
            throw new IllegalStateException("Solo un administrador puede resolver diferencias de arqueo");
        }
        if (corte.getEstadoArqueo() != EstadoDiferencia.DIFERENCIA) {
            throw new IllegalStateException("Este corte no tiene una diferencia de arqueo pendiente");
        }
        if (corte.getEstadoEntrega() == EstadoDiferencia.DIFERENCIA) {
            throw new IllegalStateException("Primero resuelve la diferencia al recibir la caja de este corte (pestaña Cajas): el arqueo depende de ese conteo");
        }
        ResolucionArqueo resolucion;
        try {
            resolucion = ResolucionArqueo.valueOf(req.resolucion());
        } catch (Exception e) {
            throw new IllegalArgumentException("Resolucion no valida");
        }
        BigDecimal diferencia = corte.getDiferenciaEfectivaArqueo();
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());
        switch (resolucion) {
            case FALTANTE -> {
                if (diferencia.signum() >= 0) throw new IllegalStateException("En este arqueo no falto dinero");
                crearFaltante(corte, req.responsableId(), diferencia.abs(), OrigenFaltante.CIERRE, req.nota(), actor);
            }
            case SOBRANTE -> {
                if (diferencia.signum() <= 0) throw new IllegalStateException("En este arqueo no sobro dinero");
            }
            case ERROR_CONTEO -> {
                CajaRegistradora caja = corte.getCajaRegistradora();
                if (caja != null && diferencia.signum() != 0) {
                    CajaRegistradora c = bloqueoFilas.bloquear(CajaRegistradora.class, caja.getId(), "Caja no encontrada");
                    boolean sigueCerrada = corteRepository.findFirstByCajaRegistradoraIdAndEstado(c.getId(), EstadoCorteCaja.ABIERTO).isEmpty();
                    boolean esUltimo = c.getUltimoCorte() != null && c.getUltimoCorte().getId().equals(corte.getId());
                    if (sigueCerrada && esUltimo && c.getMontoPendiente() != null) {
                        c.setMontoPendiente(c.getMontoPendiente().subtract(diferencia).max(BigDecimal.ZERO));
                        cajaRepository.save(c);
                    }
                }
            }
        }
        corte.setEstadoArqueo(EstadoDiferencia.RESUELTA);
        corte.setResolucionArqueo(resolucion);
        corte.setArqueoResueltoPor(actorRef);
        corte.setArqueoResueltoEn(LocalDateTime.now());
        corte.setNotaResolucionArqueo(req.nota().trim());
        return toDto(corteRepository.save(corte));
    }

    /** "Ultimas entregas de caja" (administradores, en su alcance de sucursales). */
    @Transactional(readOnly = true)
    public PageResponse<EntregaCajaDto> entregas(Usuario actor, Pageable pageable) {
        requerirAdmin(actor);
        return PageResponse.of(corteRepository.entregas(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor), pageable),
                this::toEntrega);
    }

    @Transactional(readOnly = true)
    public long contarEntregasSinResolver(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) return 0;
        return corteRepository.contarEntregasSinResolver(tenantScope.scopeId(actor), tenantScope.sucursalesPermitidas(actor));
    }

    /**
     * Resuelve una diferencia de entrega. Nunca se borra: queda RESUELTA con su causa.
     *  - RETIRO_NO_REGISTRADO: se registra el retiro con su fecha real, "registrado despues", entre
     *    los movimientos con la caja cerrada que vio esa entrega.
     *  - ERROR_CONTEO: el dinero si estaba; si el corte sigue abierto, su fondo pasa a ser lo que debia recibir.
     *  - FALTANTE: si falto dinero, se genera un Faltante a cargo del responsable; un sobrante solo queda registrado.
     */
    @Transactional
    public EntregaCajaDto resolverEntrega(Long corteId, Usuario actor, ResolverEntregaRequest req) {
        buscarEnAlcance(actor, corteId);
        CorteCaja corte = bloqueoFilas.bloquear(CorteCaja.class, corteId, "Entrega no encontrada");
        if (!movimientoService.esAdminDelCorte(corte, actor)) {
            throw new IllegalStateException("Solo un administrador puede resolver diferencias de entrega");
        }
        if (corte.getEstadoEntrega() != EstadoDiferencia.DIFERENCIA) {
            throw new IllegalStateException("Esta entrega no tiene una diferencia pendiente");
        }
        ResolucionEntrega resolucion;
        try {
            resolucion = ResolucionEntrega.valueOf(req.resolucion());
        } catch (Exception e) {
            throw new IllegalArgumentException("Resolucion no valida");
        }
        BigDecimal diferencia = corte.getDiferenciaEntrega() != null ? corte.getDiferenciaEntrega() : BigDecimal.ZERO;
        Usuario actorRef = usuarioRepository.getReferenceById(actor.getId());
        switch (resolucion) {
            case RETIRO_NO_REGISTRADO -> {
                if (diferencia.signum() >= 0) throw new IllegalStateException("En esta entrega no falto dinero");
                if (req.monto() == null || req.monto().signum() <= 0) throw new IllegalStateException("Captura el monto retirado");
                MovimientoEfectivo m = new MovimientoEfectivo();
                m.setCentro(corte.getCentro());
                m.setCajaRegistradora(corte.getCajaRegistradora());
                m.setRecibidoPorCorte(corte);
                m.setTipo(TipoMovimientoEfectivo.RETIRO);
                m.setMonto(req.monto());
                m.setConcepto("Retiro registrado después");
                m.setPersona(req.personaId() != null
                        ? movimientoService.buscarPersona(req.personaId(), corte.getCentro().getId(), actor) : actorRef);
                movimientoService.aplicarDestino(m, req.destino(), req.destinoOtro());
                m.setRegistradoPor(actorRef);
                m.setOcurridoEn(req.ocurridoEn() != null ? req.ocurridoEn() : LocalDateTime.now());
                m.setRegistradoDespues(true);
                movimientoRepository.save(m);
            }
            case ERROR_CONTEO -> {
                if (corte.getEstado() == EstadoCorteCaja.ABIERTO && corte.getMontoInicialEsperado() != null) {
                    corte.setMontoInicial(corte.getMontoInicialEsperado());
                }
            }
            case FALTANTE -> {
                if (diferencia.signum() < 0) {
                    crearFaltante(corte, req.responsableId(), diferencia.abs(), OrigenFaltante.ENTREGA, req.nota(), actor);
                }
            }
        }
        corte.setEstadoEntrega(EstadoDiferencia.RESUELTA);
        corte.setResolucionEntrega(resolucion);
        corte.setEntregaResueltaPor(actorRef);
        corte.setEntregaResueltaEn(LocalDateTime.now());
        corte.setNotaResolucionEntrega(req.nota().trim());
        return toEntrega(corteRepository.save(corte));
    }

    private void crearFaltante(CorteCaja corte, Long responsableId, BigDecimal monto, OrigenFaltante origen, String nota,
                               Usuario actor) {
        if (responsableId == null) throw new IllegalStateException("Indica quién es responsable del faltante");
        Faltante f = new Faltante();
        f.setCentro(corte.getCentro());
        f.setPersona(movimientoService.buscarPersona(responsableId, corte.getCentro().getId(), actor));
        f.setMonto(monto);
        f.setCorteOrigen(corte);
        f.setOrigen(origen);
        f.setMotivo(nota.trim());
        f.setCreadoPor(usuarioRepository.getReferenceById(actor.getId()));
        faltanteRepository.save(f);
    }

    private void requerirAdmin(Usuario actor) {
        if (!tenantScope.isAdminOSuperior(actor)) throw new IllegalStateException("Solo un administrador puede ver esto");
    }

    private EntregaCajaDto toEntrega(CorteCaja c) {
        CorteCaja anterior = c.getCorteAnterior();
        java.util.Optional<Faltante> faltante = faltanteRepository.findFirstByCorteOrigenIdAndOrigen(c.getId(), OrigenFaltante.ENTREGA);
        // Lo que conto quien recibio: no se toma de montoInicial porque un "error de conteo"
        // resuelto lo corrige despues, y aqui debe verse el conteo original.
        BigDecimal recibido = c.getMontoInicialEsperado() != null && c.getDiferenciaEntrega() != null
                ? c.getMontoInicialEsperado().add(c.getDiferenciaEntrega()) : c.getMontoInicial();
        return new EntregaCajaDto(
                c.getId(), c.getCajaRegistradora() != null ? c.getCajaRegistradora().getNombre() : null,
                anterior != null ? anterior.getId() : null,
                anterior != null ? anterior.getUsuario().getId() : null,
                anterior != null ? anterior.getUsuario().getNombre() : null,
                anterior != null ? anterior.getCerradoEn() : null,
                c.getUsuario().getNombre(), c.getAbiertoEn(), c.getMontoInicialEsperado(), recibido, c.getDiferenciaEntrega(),
                c.getEstadoEntrega() != null ? c.getEstadoEntrega().name() : null,
                c.getMetodoConteoRecibido() != null ? c.getMetodoConteoRecibido().name() : null,
                c.getNotaRecepcion(),
                c.getResolucionEntrega() != null ? c.getResolucionEntrega().name() : null,
                c.getEntregaResueltaPor() != null ? c.getEntregaResueltaPor().getNombre() : null,
                c.getEntregaResueltaEn(), c.getNotaResolucionEntrega(),
                movimientoRepository.findByRecibidoPorCorteIdOrderByCreatedAtAsc(c.getId()).stream().map(movimientoService::toDto).toList(),
                faltante.map(Faltante::getId).orElse(null),
                faltante.map(f -> f.getPersona().getNombre()).orElse(null));
    }

    /**
     * Logica comun de cierre: consolida totales, registra el arqueo (contado vs esperado) y deja
     * en la caja lo contado -- o el esperado si nadie conto -- como entrega para el siguiente turno.
     */
    private void cerrarInterno(CorteCaja corte, CorteCajaResumenDto r, BigDecimal contado, MetodoConteo metodo,
                               Usuario contadoPor, String evidencia, String notas, Usuario cerradoPor) {
        BigDecimal esperado = r.efectivoEsperado();
        BigDecimal entregado = contado != null ? contado : esperado.max(BigDecimal.ZERO);
        LocalDateTime ahora = LocalDateTime.now();

        corte.setTotalVentas(r.totalVentas());
        corte.setVentasEfectivo(r.ventasEfectivo());
        corte.setVentasTarjeta(r.ventasTarjeta());
        corte.setVentasTransferencia(r.ventasTransferencia());
        corte.setVentasOtro(r.ventasOtro());
        corte.setTotalTransacciones(r.totalTransacciones());
        corte.setCanceladas(r.canceladas());
        corte.setTotalCancelado(r.totalCancelado());
        corte.setMembresiasEfectivo(r.membresiasEfectivo());
        corte.setMembresiasTarjeta(r.membresiasTarjeta());
        corte.setMembresiasTransferencia(r.membresiasTransferencia());
        corte.setMembresiasOtro(r.membresiasOtro());
        corte.setPagosMembresia(r.pagosMembresia());
        corte.setGastos(r.totalGastos());
        corte.setTotalEntradas(r.totalEntradas());
        corte.setTotalRetiros(r.totalRetiros());
        corte.setTotalReembolsos(r.totalReembolsos());
        corte.setTotalPrestamosSalida(r.totalPrestamosSalida());
        corte.setTotalDevoluciones(r.totalDevoluciones());
        corte.setVentasCredito(r.ventasCredito());
        corte.setAbonosCreditoEfectivo(r.abonosCreditoEfectivo());
        corte.setAbonosCreditoTarjeta(r.abonosCreditoTarjeta());
        corte.setAbonosCreditoTransferencia(r.abonosCreditoTransferencia());
        corte.setMontoFinal(esperado);
        corte.setMontoContado(contado);
        corte.setDiferenciaEfectivo(contado != null ? contado.subtract(esperado) : null);
        corte.setMetodoConteo(metodo);
        corte.setContadoPor(contadoPor);
        corte.setEvidenciaConteoUrl(evidencia);
        corte.setMontoEntregado(entregado);
        corte.setEstadoArqueo(contado == null ? EstadoDiferencia.NINGUNA
                : contado.compareTo(esperado) == 0 ? EstadoDiferencia.OK : EstadoDiferencia.DIFERENCIA);
        corte.setEstado(EstadoCorteCaja.CERRADO);
        corte.setCerradoEn(ahora);
        corte.setCerradoPor(cerradoPor);
        if (notas != null) corte.setNotas(notas);
        corteRepository.save(corte);

        if (corte.getCajaRegistradora() != null) {
            CajaRegistradora caja = bloqueoFilas.bloquear(CajaRegistradora.class, corte.getCajaRegistradora().getId(), "Caja no encontrada");
            caja.setMontoPendiente(entregado);
            caja.setMetodoConteoPendiente(metodo);
            caja.setContadoPendientePor(contadoPor);
            caja.setContadoPendienteEn(ahora);
            caja.setUltimoCorte(corte);
            cajaRepository.save(caja);
        }
    }

    private static void asegurarAbierto(CorteCaja corte) {
        if (corte.getEstado() != EstadoCorteCaja.ABIERTO) throw new IllegalStateException("El corte ya esta cerrado");
    }

    private static BigDecimal requerirContado(BigDecimal contado) {
        if (contado == null) throw new IllegalStateException("Captura cuanto efectivo se conto");
        return contado;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String truncar(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    public CorteCajaDto toDto(CorteCaja c) {
        CajaRegistradora caja = c.getCajaRegistradora();
        String sucursalNombre = caja != null && caja.getSucursal() != null ? caja.getSucursal().getNombre()
                : c.getUsuario().getSucursal() != null ? c.getUsuario().getSucursal().getNombre() : null;
        CorteCaja anterior = c.getCorteAnterior();
        return new CorteCajaDto(
                c.getId(), c.getUsuario().getId(), c.getUsuario().getNombre(), sucursalNombre,
                c.getCerradoPor() != null ? c.getCerradoPor().getNombre() : null,
                c.getMontoInicial(), c.getMontoFinal(), c.getGastos(), c.getTotalVentas(),
                c.getVentasEfectivo(), c.getVentasTarjeta(), c.getVentasTransferencia(), c.getVentasOtro(),
                c.getTotalTransacciones(), c.getCanceladas(), c.getTotalCancelado(),
                c.getEstado().name(), c.getNotas(), c.getAbiertoEn(), c.getCerradoEn(),
                caja != null ? caja.getId() : null, caja != null ? caja.getNombre() : null,
                anterior != null ? anterior.getId() : null,
                anterior != null ? anterior.getUsuario().getNombre() : null,
                c.getMontoInicialEsperado(),
                c.getMetodoConteoRecibido() != null ? c.getMetodoConteoRecibido().name() : null,
                c.getNotaRecepcion(),
                c.getEstadoEntrega() != null ? c.getEstadoEntrega().name() : null,
                c.getDiferenciaEntrega(),
                c.getMembresiasEfectivo(), c.getMembresiasTarjeta(), c.getMembresiasTransferencia(), c.getMembresiasOtro(),
                c.getPagosMembresia(), c.getTotalEntradas(), c.getTotalRetiros(), c.getTotalReembolsos(),
                c.getTotalPrestamosSalida(), c.getTotalDevoluciones(),
                c.getMontoContado(), c.getDiferenciaEfectivo(),
                c.getMetodoConteo() != null ? c.getMetodoConteo().name() : null,
                c.getContadoPor() != null ? c.getContadoPor().getNombre() : null,
                c.getEvidenciaConteoUrl(),
                c.getEstadoArqueo() != null ? c.getEstadoArqueo().name() : null,
                c.getMontoEntregado(),
                c.getResolucionEntrega() != null ? c.getResolucionEntrega().name() : null,
                c.getEntregaResueltaPor() != null ? c.getEntregaResueltaPor().getNombre() : null,
                c.getEntregaResueltaEn(), c.getNotaResolucionEntrega(),
                c.getResolucionArqueo() != null ? c.getResolucionArqueo().name() : null,
                c.getArqueoResueltoPor() != null ? c.getArqueoResueltoPor().getNombre() : null,
                c.getArqueoResueltoEn(), c.getNotaResolucionArqueo(),
                c.getDiferenciaEfectivaArqueo(),
                caja != null && caja.getSucursal() != null ? caja.getSucursal().getId()
                        : c.getUsuario().getSucursal() != null ? c.getUsuario().getSucursal().getId() : null,
                c.getVentasCredito(), c.getAbonosCreditoEfectivo(), c.getAbonosCreditoTarjeta(), c.getAbonosCreditoTransferencia(),
                c.isReporteFinDiaDisponible(),
                c.getReporteFinDia() != null ? c.getReporteFinDia().getEstado().name() : null,
                c.getReporteFinDia() != null ? c.getReporteFinDia().getDisparo().name() : null,
                c.getReporteFinDia() != null ? c.getReporteFinDia().getEnviadoEn() : null,
                c.getReporteFinDia() != null ? c.getReporteFinDia().getReenviadoEn() : null,
                c.getReporteFinDia() != null ? c.getReporteFinDia().getUltimoError() : null
        );
    }
}
