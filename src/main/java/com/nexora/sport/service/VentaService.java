package com.nexora.sport.service;

import com.nexora.sport.dto.*;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Punto de venta: registra ventas de mostrador, descuenta inventario y las liga a Caja. */
@Service
public class VentaService {

    private final VentaRepository ventaRepository;
    private final CorteCajaRepository corteRepository;
    private final ArticuloInventarioRepository articuloRepository;
    private final MovimientoInventarioRepository movimientoInventarioRepository;
    private final CentroRepository centroRepository;
    private final CajaService cajaService;
    private final MailService mailService;
    private final TicketPdfService ticketPdfService;
    private final EscPosTicketService escPosTicketService;
    private final InventarioService inventarioService;
    private final UsuarioRepository usuarioRepository;
    private final SucursalRepository sucursalRepository;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;
    private final CancelacionEnCaja cancelacionEnCaja;
    private final CreditoService creditoService;
    private final String frontendUrl;

    public VentaService(VentaRepository ventaRepository, CorteCajaRepository corteRepository,
                         ArticuloInventarioRepository articuloRepository, MovimientoInventarioRepository movimientoInventarioRepository,
                         CentroRepository centroRepository, CajaService cajaService, MailService mailService,
                         TicketPdfService ticketPdfService, EscPosTicketService escPosTicketService,
                         InventarioService inventarioService, UsuarioRepository usuarioRepository,
                         SucursalRepository sucursalRepository, TenantScope tenantScope, BloqueoFilas bloqueoFilas,
                         CancelacionEnCaja cancelacionEnCaja, CreditoService creditoService,
                         @org.springframework.beans.factory.annotation.Value("${app.frontend.url}") String frontendUrl) {
        this.frontendUrl = frontendUrl == null ? "" : frontendUrl.replaceAll("/+$", "");
        this.creditoService = creditoService;
        this.bloqueoFilas = bloqueoFilas;
        this.cancelacionEnCaja = cancelacionEnCaja;
        this.ventaRepository = ventaRepository;
        this.corteRepository = corteRepository;
        this.articuloRepository = articuloRepository;
        this.movimientoInventarioRepository = movimientoInventarioRepository;
        this.centroRepository = centroRepository;
        this.cajaService = cajaService;
        this.mailService = mailService;
        this.ticketPdfService = ticketPdfService;
        this.escPosTicketService = escPosTicketService;
        this.inventarioService = inventarioService;
        this.usuarioRepository = usuarioRepository;
        this.sucursalRepository = sucursalRepository;
        this.tenantScope = tenantScope;
    }

    /** Manda el ticket de la venta en PDF al correo del cliente, con el diseño de marca del centro.
     * Best effort (@Async en MailService): no debe tumbar la venta. */
    private void enviarTicketPorCorreo(Venta venta) {
        byte[] pdf = ticketPdfService.generar(venta);
        CorreoPlantilla.Marca marca = CorreoPlantilla.Marca.de(venta.getCentro(), frontendUrl);
        String html = CorreoPlantilla.documento(marca, "Tu ticket de compra",
                "Gracias por tu compra #" + venta.getId(),
                CorreoPlantilla.parrafo("¡Gracias por tu compra!")
                + CorreoPlantilla.cajaDato(marca, "Folio de compra",
                    "<span style=\"font-size:16px;font-weight:700;color:#0f172a;\">#" + venta.getId() + "</span>")
                + CorreoPlantilla.parrafo("Adjuntamos tu ticket en PDF."));
        mailService.enviarConAdjuntoHtml(MailService.Remitente.de(venta.getCentro()), venta.getClienteEmail(),
                "Tu ticket de compra #" + venta.getId(),
                "Gracias por tu compra. Adjuntamos tu ticket en PDF.", html, "ticket-" + venta.getId() + ".pdf", pdf);
    }

    /** Sucursal a grabar en la venta (seccion 36 del encargo): la activa del actor si tiene
     * una fija, o null en el caso raro de un Dueno/SUPER_ADMIN sin sucursal activa elegida
     * (ver Venta#sucursal). */
    private Sucursal sucursalParaVenta(Usuario actor) {
        Long sucursalId = tenantScope.sucursalActivaId(actor);
        return sucursalId != null ? sucursalRepository.getReferenceById(sucursalId) : null;
    }

    @Transactional(readOnly = true)
    public String ticketEscPos(Long id) {
        return escPosTicketService.build(buscar(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<VentaDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(ventaRepository.findByCentroIdOrderByCreatedAtDesc(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    /** Visibilidad en 2 niveles (seccion 36 del encargo, mismo patron que CorteCajaService):
     *  - Dueno/SUPER_ADMIN: todo el centro, "en vivo", con filtros libres (sucursal, vendedor,
     *    fechas, cliente, metodo, estado).
     *  - Encargado/Recepcion/Caja-Ventas: solo las ventas de SU(S) sucursal(es) autorizada(s)
     *    -- de cualquier vendedor que haya trabajado ahi -- sin poder elegir otra. Los filtros
     *    de sucursal/vendedor solo tienen efecto para Dueno/SUPER_ADMIN (ver nota del repositorio). */
    @Transactional(readOnly = true)
    public PageResponse<VentaDto> listar(Usuario actor, LocalDate desde, LocalDate hasta, String cliente,
                                          MetodoPago metodoPago, EstadoVenta estado, Long usuarioIdFiltro,
                                          Long sucursalIdFiltro, Pageable pageable) {
        Long centroId = tenantScope.scopeId(actor);
        LocalDateTime desdeFecha = desde != null ? desde.atStartOfDay() : null;
        LocalDateTime hastaFecha = hasta != null ? hasta.plusDays(1).atStartOfDay() : null;
        String texto = (cliente == null || cliente.isBlank()) ? null : cliente;

        java.util.Set<Long> sucursalesAutorizadas = null;
        Long sucursalId = null;
        Long usuarioId = null;
        if (tenantScope.isSupervisorOSuperior(actor)) {
            sucursalId = sucursalIdFiltro;
            usuarioId = usuarioIdFiltro;
        } else {
            sucursalesAutorizadas = tenantScope.sucursalesPermitidas(actor);
        }

        return PageResponse.of(
                ventaRepository.buscar(centroId, desdeFecha, hastaFecha, texto, metodoPago, estado, usuarioId, sucursalesAutorizadas, sucursalId, pageable),
                this::toDto);
    }

    public Venta buscar(Long id) {
        return ventaRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Venta no encontrada"));
    }

    /** Nunca devuelve una venta de otro centro, ni una fuera del alcance del actor (mismas
     * reglas que listar()) -- evita que listar() sea la UNICA barrera y alguien vea el
     * detalle de una venta ajena adivinando/incrementando el id. */
    public Venta buscarEnAlcance(Usuario actor, Long id) {
        Venta venta = buscar(id);
        if (!venta.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Venta no encontrada");
        }
        if (!tenantScope.isSupervisorOSuperior(actor)) {
            Long sucursalVenta = venta.getSucursal() != null ? venta.getSucursal().getId() : null;
            if (!tenantScope.sucursalPermite(actor, sucursalVenta)) {
                throw new ResourceNotFoundException("Venta no encontrada");
            }
        }
        return venta;
    }

    @Transactional(readOnly = true)
    public VentaDto obtener(Usuario actor, Long id) {
        return toDto(buscarEnAlcance(actor, id));
    }

    @Transactional
    public VentaDto crear(Usuario actor, VentaRequest request) {
        Long centroId = tenantScope.scopeId(actor);
        // Sin corte abierto solo se puede vender a credito sin recibir dinero: se suma a la deuda y
        // no entra nada a la caja. Si deja algun pago, tiene que quedar en un corte.
        boolean esCredito = MetodoPago.CREDITO.name().equals(request.metodoPago());
        boolean creditoSinPago = esCredito && (request.creditoAbono() == null || request.creditoAbono().signum() == 0);
        CorteCaja corte = corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO).orElse(null);
        if (corte == null && !creditoSinPago) {
            throw new IllegalStateException(esCredito
                    ? "Para recibir el pago que deja el cliente debes abrir un corte de caja"
                    : "Debes abrir un corte de caja antes de registrar ventas");
        }

        Venta venta = new Venta();
        venta.setCentro(centroRepository.getReferenceById(centroId));
        // getReferenceById (no el "actor" detached de @AuthenticationPrincipal): toDto() lee
        // v.getUsuario().getSucursal() (lazy) para armar sucursalNombre -- sobre el actor
        // detached eso revienta con LazyInitializationException (su sesion de carga ya cerro,
        // ver TenantScope#fresh); esta referencia si queda ligada a la transaccion activa.
        venta.setUsuario(usuarioRepository.getReferenceById(actor.getId()));
        venta.setSucursal(sucursalParaVenta(actor));
        venta.setCorteCaja(corte);
        venta.setClienteNombre(request.clienteNombre());
        venta.setClienteEmail(request.clienteEmail());
        venta.setMetodoPago(MetodoPago.valueOf(request.metodoPago()));
        MetodosCobro.validar(venta.getCentro(), venta.getMetodoPago());
        venta.setTipoTicket(TipoTicket.valueOf(request.tipoTicket()));
        venta.setNotas(request.notas());

        // Bloqueo de los articulos ANTES de leer su stock (homologado con DemoPV): dos ventas, o
        // una venta y la confirmacion de un apartado, sobre la ultima pieza quedan en fila; la
        // segunda lee el stock ya descontado y falla. Se valida el total por articulo, por si
        // el mismo articulo viene en dos lineas del carrito.
        java.util.Map<Long, ArticuloInventario> bloqueados = bloqueoFilas.bloquearEnOrden(ArticuloInventario.class,
                request.items().stream().map(VentaRequest.ItemRequest::articuloId).toList(), "Articulo no encontrado");
        java.util.Map<Long, Integer> pedidoPorArticulo = new java.util.HashMap<>();
        request.items().forEach(ir -> pedidoPorArticulo.merge(ir.articuloId(), ir.cantidad(), Integer::sum));

        BigDecimal subtotal = BigDecimal.ZERO;
        // Lo que aun se podria descontar dentro de los topes de cada articulo: el descuento global
        // (si llega) no puede pasar de ahi, para no saltarse los topes por esa otra via.
        BigDecimal margenDescuento = BigDecimal.ZERO;
        for (VentaRequest.ItemRequest ir : request.items()) {
            ArticuloInventario articulo = bloqueados.get(ir.articuloId());
            if (articulo.getStock() < pedidoPorArticulo.get(ir.articuloId())) {
                throw new IllegalStateException("Stock insuficiente para " + articulo.getNombre() + " (disponible: " + articulo.getStock() + ")");
            }
            // Cada sucursal vende SOLO su propio inventario (seccion 31 del encargo): ver
            // otras sucursales es de lectura (InventarioService#buscarEnOtrasSucursales),
            // nunca una via para vender desde ahi.
            if (!tenantScope.sucursalPermite(actor, articulo.getSucursal().getId())) {
                throw new ResourceNotFoundException("Articulo no encontrado");
            }
            if (!articulo.isActivo()) {
                throw new IllegalStateException("Articulo inactivo: " + articulo.getNombre());
            }
            if (!articulo.isVendible()) {
                throw new IllegalStateException("Articulo no marcado como vendible: " + articulo.getNombre());
            }
            // Credito a plazo: solo se puede dar credito de los productos que el centro marco elegibles.
            if (esCredito && venta.getCentro().isCreditoPlazosActivo() && !venta.getCentro().articuloElegibleCredito(articulo)) {
                throw new IllegalStateException("Este producto no está habilitado para crédito: " + articulo.getNombre());
            }
            if (articulo.getStock() < ir.cantidad()) {
                throw new IllegalStateException("Stock insuficiente para " + articulo.getNombre() + " (disponible: " + articulo.getStock() + ")");
            }
            BigDecimal precio = articulo.getPrecioVenta() != null ? articulo.getPrecioVenta() : BigDecimal.ZERO;
            BigDecimal descuentoLinea = ir.descuento() != null ? ir.descuento() : BigDecimal.ZERO;
            BigDecimal bruto = precio.multiply(BigDecimal.valueOf(ir.cantidad()));
            // venta_items.subtotal es NUMERIC(12,2): el importe de una linea tiene el mismo tope que el cobro.
            if (bruto.compareTo(new BigDecimal(com.nexora.sport.dto.Limites.DINERO_12_2)) > 0) {
                throw new IllegalArgumentException("El importe de " + articulo.getNombre() + " pasa del máximo permitido");
            }
            TopeDescuento.validarAplicacion(actor, articulo.getNombre(), descuentoLinea, bruto, ir.cantidad(),
                    articulo.getDescuentoMaximoMonto(), articulo.getDescuentoMaximoPorcentaje());
            margenDescuento = margenDescuento.add(TopeDescuento.maximoPermitido(bruto, ir.cantidad(),
                    articulo.getDescuentoMaximoMonto(), articulo.getDescuentoMaximoPorcentaje()).subtract(descuentoLinea));
            BigDecimal subtotalLinea = bruto.subtract(descuentoLinea);

            VentaItem item = new VentaItem();
            item.setVenta(venta);
            item.setArticulo(articulo);
            item.setArticuloNombre(articulo.getNombre());
            item.setPrecioUnitario(precio);
            item.setCantidad(ir.cantidad());
            item.setDescuento(descuentoLinea);
            item.setSubtotal(subtotalLinea);
            venta.getItems().add(item);
            subtotal = subtotal.add(subtotalLinea);
        }

        // Sin sucursal activa ni corte: la venta es de la sucursal de lo que se vendio.
        if (venta.getSucursal() == null && corte == null && !venta.getItems().isEmpty()) {
            venta.setSucursal(venta.getItems().get(0).getArticulo().getSucursal());
        }

        BigDecimal descuentoGlobal = request.descuento() != null ? request.descuento() : BigDecimal.ZERO;
        if (descuentoGlobal.signum() < 0) throw new IllegalArgumentException("El descuento no es valido");
        if (descuentoGlobal.signum() > 0) {
            if (!com.nexora.sport.security.PermisoEvaluator.tiene(actor, com.nexora.sport.model.Permiso.DESCUENTOS_APLICAR)) {
                throw new IllegalStateException("No tienes permiso para aplicar descuentos; pidele al dueño que te lo otorgue");
            }
            if (descuentoGlobal.compareTo(margenDescuento) > 0) {
                throw new IllegalStateException("El descuento de la venta pasa de los topes de descuento de sus articulos (maximo $" + margenDescuento + ")");
            }
        }
        BigDecimal impuesto = request.impuesto() != null ? request.impuesto() : BigDecimal.ZERO;
        BigDecimal total = subtotal.subtract(descuentoGlobal).add(impuesto);
        if (total.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("El total de la venta no puede ser negativo");
        }
        venta.setSubtotal(subtotal);
        venta.setDescuento(descuentoGlobal);
        venta.setImpuesto(impuesto);
        venta.setTotal(total);

        if (venta.getMetodoPago() == MetodoPago.EFECTIVO) {
            BigDecimal recibido = request.montoRecibido();
            if (recibido == null || recibido.compareTo(total) < 0) {
                throw new IllegalArgumentException("El monto recibido debe cubrir el total de la venta");
            }
            venta.setMontoRecibido(recibido);
            venta.setCambio(recibido.subtract(total));
        }

        // Venta a credito (fiado): QR del alumno obligatorio, limite de deuda y lo que deja.
        CreditoEnVenta credito = null;
        if (venta.getMetodoPago() == MetodoPago.CREDITO) {
            credito = aplicarCredito(actor, venta, request.creditoQr(), request.creditoAlumnoId(), request.creditoIdentificacionValidada(),
                    request.creditoAbono(), request.creditoMetodoAbono(), request.montoRecibido());
        }

        venta = ventaRepository.save(venta);

        for (VentaItem item : venta.getItems()) {
            ArticuloInventario articulo = item.getArticulo();
            int anterior = articulo.getStock();
            int nuevo = anterior - item.getCantidad();
            articulo.setStock(nuevo);
            articuloRepository.save(articulo);

            MovimientoInventario mov = new MovimientoInventario();
            mov.setArticulo(articulo);
            mov.setTipo(TipoMovimientoInventario.SALIDA);
            mov.setStockAnterior(anterior);
            mov.setStockNuevo(nuevo);
            mov.setRazon("Venta #" + venta.getId());
            mov.setRegistradoPor(actor);
            movimientoInventarioRepository.save(mov);

            inventarioService.verificarUmbralesStock(articulo, anterior);
        }

        if (venta.getMetodoPago() == MetodoPago.CREDITO) {
            // Sin ingreso por la venta: el ingreso es lo que deja ahora y lo que pague despues.
            registrarCredito(venta, credito, corte, actor);
        } else {
            venta.setMovimientoFinanciero(cajaService.registrarIngresoDeVenta(centroId, venta, actor));
        }
        venta = ventaRepository.save(venta);

        if ((venta.getTipoTicket() == TipoTicket.DIGITAL || venta.getTipoTicket() == TipoTicket.AMBOS)
                && venta.getClienteEmail() != null && !venta.getClienteEmail().isBlank()) {
            enviarTicketPorCorreo(venta);
        }

        return toDto(venta);
    }

    private record CreditoEnVenta(Alumno alumno, BigDecimal abono, MetodoPago metodoAbono) {}

    /** Valida la venta a credito y deja en ella los datos del alumno y de lo que paga. Se llama antes de guardarla. */
    private CreditoEnVenta aplicarCredito(Usuario actor, Venta venta, String qr, Long alumnoId, Boolean identificacionValidada,
                                          BigDecimal abono, String metodoAbonoStr, BigDecimal recibido) {
        BigDecimal deja = abono != null ? abono : BigDecimal.ZERO;
        BigDecimal total = venta.getTotal();
        Alumno alumno = creditoService.validarVenta(actor, qr, alumnoId, identificacionValidada, total, deja);
        venta.setCreditoConIdentificacion(qr == null || qr.isBlank());
        venta.setAlumnoCredito(alumno);
        venta.setCreditoAbono(deja);
        venta.setCreditoInteres(creditoService.interesDeVenta(alumno.getCentro(), total.subtract(deja)));
        venta.setCreditoSaldoAnterior(creditoService.saldo(alumno.getId()));
        MetodoPago metodoAbono = null;
        if (deja.signum() > 0) {
            metodoAbono = CreditoService.metodoAbono(metodoAbonoStr != null ? metodoAbonoStr : "");
            MetodosCobro.validar(alumno.getCentro(), metodoAbono);
            venta.setCreditoMetodoAbono(metodoAbono);
            if (metodoAbono == MetodoPago.EFECTIVO) {
                if (recibido == null || recibido.compareTo(deja) < 0) {
                    throw new IllegalArgumentException("Lo que entrega en efectivo debe cubrir el pago que deja");
                }
                venta.setMontoRecibido(recibido);
                venta.setCambio(recibido.subtract(deja));
            }
        }
        if (venta.getClienteNombre() == null || venta.getClienteNombre().isBlank()) venta.setClienteNombre(alumno.getNombre());
        return new CreditoEnVenta(alumno, deja, metodoAbono);
    }

    private void registrarCredito(Venta venta, CreditoEnVenta c, CorteCaja corte, Usuario actor) {
        creditoService.registrarVenta(venta, c.alumno(), c.abono(), c.metodoAbono(), venta.getMontoRecibido(), corte, actor);
        venta.setCreditoSaldoDespues(creditoService.saldo(c.alumno().getId()));
    }

    /** Completa un apartado ya confirmado: genera una Venta real a partir de sus lineas, SIN volver a descontar stock (ya se descarto al confirmar). */
    @Transactional
    public VentaDto completarDesdeApartado(Apartado apartado, ApartadoCompleteRequest request, Usuario actor) {
        Long centroId = apartado.getCentro().getId();
        BigDecimal montoRecibido = request.montoRecibido();
        String clienteEmailOverride = request.clienteEmail();
        // Misma regla que en el POS: sin corte solo a credito y sin dejar dinero.
        boolean creditoSinPago = MetodoPago.CREDITO.name().equals(request.metodoPago())
                && (request.creditoAbono() == null || request.creditoAbono().signum() == 0);
        CorteCaja corte = corteRepository.findFirstByUsuarioIdAndEstado(actor.getId(), EstadoCorteCaja.ABIERTO).orElse(null);
        if (corte == null && !creditoSinPago) {
            throw new IllegalStateException("Debes abrir un corte de caja antes de completar un apartado");
        }

        String emailEfectivo = (clienteEmailOverride != null && !clienteEmailOverride.isBlank())
                ? clienteEmailOverride : apartado.getClienteEmail();

        Venta venta = new Venta();
        venta.setCentro(centroRepository.getReferenceById(centroId));
        venta.setUsuario(usuarioRepository.getReferenceById(actor.getId()));
        venta.setSucursal(sucursalParaVenta(actor));
        venta.setCorteCaja(corte);
        venta.setClienteNombre(apartado.getClienteNombre());
        venta.setClienteEmail(emailEfectivo);
        venta.setMetodoPago(MetodoPago.valueOf(request.metodoPago()));
        MetodosCobro.validar(venta.getCentro(), venta.getMetodoPago());
        venta.setTipoTicket(TipoTicket.valueOf(request.tipoTicket()));
        venta.setNotas("Generada desde el apartado #" + apartado.getId());

        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal descuentoTotal = BigDecimal.ZERO;
        boolean esCredito = MetodoPago.CREDITO.name().equals(request.metodoPago());
        for (ApartadoItem ai : apartado.getItems()) {
            // Credito a plazo: solo se puede dar credito de los productos que el centro marco elegibles.
            if (esCredito && venta.getCentro().isCreditoPlazosActivo() && ai.getArticulo() != null
                    && !venta.getCentro().articuloElegibleCredito(ai.getArticulo())) {
                throw new IllegalStateException("Este producto no está habilitado para crédito: " + ai.getArticuloNombre());
            }
            VentaItem item = new VentaItem();
            item.setVenta(venta);
            item.setArticulo(ai.getArticulo());
            item.setArticuloNombre(ai.getArticuloNombre());
            item.setPrecioUnitario(ai.getPrecioUnitario());
            item.setCantidad(ai.getCantidad());
            item.setDescuento(ai.getDescuento());
            item.setSubtotal(ai.getSubtotal());
            venta.getItems().add(item);
            subtotal = subtotal.add(ai.getPrecioUnitario().multiply(BigDecimal.valueOf(ai.getCantidad())));
            descuentoTotal = descuentoTotal.add(ai.getDescuento());
        }
        BigDecimal total = subtotal.subtract(descuentoTotal);
        venta.setSubtotal(subtotal);
        venta.setDescuento(descuentoTotal);
        venta.setImpuesto(BigDecimal.ZERO);
        venta.setTotal(total);

        if (venta.getMetodoPago() == MetodoPago.EFECTIVO) {
            if (montoRecibido == null || montoRecibido.compareTo(total) < 0) {
                throw new IllegalArgumentException("El monto recibido debe cubrir el total del apartado");
            }
            venta.setMontoRecibido(montoRecibido);
            venta.setCambio(montoRecibido.subtract(total));
        }
        if (venta.getSucursal() == null && !venta.getItems().isEmpty() && venta.getItems().get(0).getArticulo() != null) {
            venta.setSucursal(venta.getItems().get(0).getArticulo().getSucursal());
        }

        if (venta.getMetodoPago() == MetodoPago.CREDITO) {
            CreditoEnVenta credito = aplicarCredito(actor, venta, request.creditoQr(), request.creditoAlumnoId(),
                    request.creditoIdentificacionValidada(), request.creditoAbono(), request.creditoMetodoAbono(), montoRecibido);
            venta = ventaRepository.save(venta);
            registrarCredito(venta, credito, corte, actor);
        } else {
            venta.setMovimientoFinanciero(cajaService.registrarIngresoDeVenta(centroId, venta, actor));
        }
        venta = ventaRepository.save(venta);

        if ((venta.getTipoTicket() == TipoTicket.DIGITAL || venta.getTipoTicket() == TipoTicket.AMBOS)
                && venta.getClienteEmail() != null && !venta.getClienteEmail().isBlank()) {
            enviarTicketPorCorreo(venta);
        }

        return toDto(venta);
    }

    @Transactional
    public VentaDto cancelar(Long id, Usuario actor) {
        if (!com.nexora.sport.security.PermisoEvaluator.tiene(actor, com.nexora.sport.model.Permiso.VENTAS_CANCELAR)) {
            throw new IllegalStateException("No tienes permiso para cancelar ventas");
        }
        // Bloqueo de la venta: cancelarla dos veces a la vez devolveria el stock doble.
        Venta venta = bloqueoFilas.bloquear(Venta.class, id, "Venta no encontrada");
        if (!venta.getCentro().getId().equals(tenantScope.scopeId(actor))) {
            throw new ResourceNotFoundException("Venta no encontrada");
        }
        if (venta.getEstado() != EstadoVenta.COMPLETADA) {
            throw new IllegalStateException("Esta venta ya esta cancelada");
        }
        // Antes de tocar inventario: si la caja no lo permite (turno de otro, efectivo ya
        // retirado, turno cerrado sin corte abierto para devolver) no se cancela nada.
        cancelacionEnCaja.aplicar(venta.getCorteCaja(), venta.getMetodoPago(), venta.getTotal(),
                "Devolución venta #" + venta.getId() + (venta.getClienteNombre() != null ? " · " + venta.getClienteNombre() : ""),
                actor, venta.getId(), null);
        java.util.Map<Long, ArticuloInventario> bloqueados = bloqueoFilas.bloquearEnOrden(ArticuloInventario.class,
                venta.getItems().stream().map(i -> i.getArticulo() != null ? i.getArticulo().getId() : null).toList(),
                "Articulo no encontrado");
        for (VentaItem item : venta.getItems()) {
            if (item.getArticulo() == null) continue;
            ArticuloInventario articulo = bloqueados.get(item.getArticulo().getId());
            int anterior = articulo.getStock();
            int nuevo = anterior + item.getCantidad();
            articulo.setStock(nuevo);
            articuloRepository.save(articulo);

            MovimientoInventario mov = new MovimientoInventario();
            mov.setArticulo(articulo);
            mov.setTipo(TipoMovimientoInventario.ENTRADA);
            mov.setStockAnterior(anterior);
            mov.setStockNuevo(nuevo);
            mov.setRazon("Cancelacion de venta #" + venta.getId());
            mov.setRegistradoPor(actor);
            movimientoInventarioRepository.save(mov);

            inventarioService.verificarUmbralesStock(articulo, anterior);
        }
        if (venta.getMetodoPago() == MetodoPago.CREDITO) {
            // Se cancela su cargo y lo que se dejo al comprar (ese dinero se regresa).
            creditoService.cancelarPorVenta(venta, actor);
        }
        venta.setEstado(EstadoVenta.CANCELADA);
        venta.setCanceladaPor(actor);
        venta.setCanceladaEn(java.time.LocalDateTime.now());
        // Sin esto, el ingreso de una venta cancelada seguia contando en dashboard/reportes
        // (que leen MovimientoFinanciero.anulado=false), aunque el corte de caja la excluyera
        // correctamente por leer Venta.estado directo. Ver PagoMembresiaService#cancelarPago
        // para el mismo patron ya usado con membresias.
        if (venta.getMovimientoFinanciero() != null) {
            cajaService.anularMovimiento(venta.getMovimientoFinanciero().getId(), actor);
        }
        return toDto(ventaRepository.save(venta));
    }

    public VentaDto toDto(Venta v) {
        List<VentaItemDto> items = v.getItems().stream().map(i -> new VentaItemDto(
                i.getId(), i.getArticulo().getId(), i.getArticuloNombre(), i.getPrecioUnitario(),
                i.getCantidad(), i.getDescuento(), i.getSubtotal()
        )).toList();
        return new VentaDto(
                v.getId(), v.getCorteCaja() != null ? v.getCorteCaja().getId() : null, v.getUsuario().getNombre(),
                v.getSucursal() != null ? v.getSucursal().getNombre() : null,
                v.getClienteNombre(), v.getClienteEmail(),
                v.getSubtotal(), v.getDescuento(), v.getImpuesto(), v.getTotal(), v.getMontoRecibido(), v.getCambio(),
                v.getMetodoPago().name(), v.getTipoTicket().name(), v.getEstado().name(), v.getNotas(), v.getCreatedAt(), items,
                v.getAlumnoCredito() != null ? v.getAlumnoCredito().getId() : null,
                v.getAlumnoCredito() != null ? v.getAlumnoCredito().getNombre() : null,
                v.getCreditoSaldoAnterior(), v.getCreditoAbono(),
                v.getCreditoMetodoAbono() != null ? v.getCreditoMetodoAbono().name() : null,
                v.getCreditoSaldoDespues(), v.getCreditoInteres()
        );
    }
}
