package com.nexora.sport.service;

import com.nexora.sport.dto.CompraDto;
import com.nexora.sport.dto.CompraRequest;
import com.nexora.sport.dto.FaltanteIngresarDto;
import com.nexora.sport.dto.MovimientoEfectivoRequest;
import com.nexora.sport.dto.PageResponse;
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

@Service
public class CompraService {

    private final CompraRepository compraRepository;
    private final CompraItemRepository compraItemRepository;
    private final ProveedorRepository proveedorRepository;
    private final ArticuloInventarioRepository articuloRepository;
    private final SucursalRepository sucursalRepository;
    private final MovimientoInventarioRepository movimientoInventarioRepository;
    private final CategoriaMovimientoRepository categoriaMovimientoRepository;
    private final MovimientoFinancieroRepository movimientoFinancieroRepository;
    private final CorteCajaRepository corteCajaRepository;
    private final CajaRegistradoraRepository cajaRegistradoraRepository;
    private final MovimientoEfectivoService movimientoEfectivoService;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;

    public CompraService(CompraRepository compraRepository, CompraItemRepository compraItemRepository,
                          ProveedorRepository proveedorRepository,
                          ArticuloInventarioRepository articuloRepository, SucursalRepository sucursalRepository,
                          MovimientoInventarioRepository movimientoInventarioRepository,
                          CategoriaMovimientoRepository categoriaMovimientoRepository,
                          MovimientoFinancieroRepository movimientoFinancieroRepository,
                          CorteCajaRepository corteCajaRepository, CajaRegistradoraRepository cajaRegistradoraRepository,
                          MovimientoEfectivoService movimientoEfectivoService,
                          CentroRepository centroRepository, TenantScope tenantScope, BloqueoFilas bloqueoFilas) {
        this.compraRepository = compraRepository;
        this.compraItemRepository = compraItemRepository;
        this.proveedorRepository = proveedorRepository;
        this.articuloRepository = articuloRepository;
        this.sucursalRepository = sucursalRepository;
        this.movimientoInventarioRepository = movimientoInventarioRepository;
        this.categoriaMovimientoRepository = categoriaMovimientoRepository;
        this.movimientoFinancieroRepository = movimientoFinancieroRepository;
        this.corteCajaRepository = corteCajaRepository;
        this.cajaRegistradoraRepository = cajaRegistradoraRepository;
        this.movimientoEfectivoService = movimientoEfectivoService;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
        this.bloqueoFilas = bloqueoFilas;
    }

    @Transactional(readOnly = true)
    public PageResponse<CompraDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(compraRepository.findByCentroId(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    /** Cajas del centro con un corte ABIERTO ahora: para elegir de cual sale el efectivo de la compra. */
    @Transactional(readOnly = true)
    public List<CajaConCorteDto> cajasConCorteAbierto(Usuario actor) {
        Long centroId = tenantScope.scopeId(actor);
        return corteCajaRepository.findByCentroIdAndEstado(centroId, EstadoCorteCaja.ABIERTO).stream()
                .filter(c -> c.getCajaRegistradora() != null)
                // Solo las cajas de las sucursales que el actor puede operar: un encargado de una
                // sucursal no ve/usa el efectivo de la caja de otra (ver TenantScope#sucursalPermite).
                .filter(c -> tenantScope.sucursalPermite(actor,
                        c.getCajaRegistradora().getSucursal() != null ? c.getCajaRegistradora().getSucursal().getId() : null))
                .map(c -> new CajaConCorteDto(c.getCajaRegistradora().getId(),
                        c.getCajaRegistradora().getNombre(),
                        c.getCajaRegistradora().getSucursal() != null ? c.getCajaRegistradora().getSucursal().getId() : null,
                        c.getCajaRegistradora().getSucursal() != null ? c.getCajaRegistradora().getSucursal().getNombre() : null,
                        c.getId()))
                .toList();
    }

    public record CajaConCorteDto(Long cajaId, String cajaNombre, Long sucursalId, String sucursalNombre, Long corteId) {}

    private Compra buscar(Long id) {
        return compraRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Compra no encontrada"));
    }

    @Transactional
    public CompraDto crear(Usuario actor, CompraRequest request) {
        Long centroId = tenantScope.scopeId(actor);
        Proveedor proveedor = proveedorRepository.findById(request.proveedorId())
                .orElseThrow(() -> new ResourceNotFoundException("Proveedor no encontrado"));
        AlcanceCentro.exigir(proveedor.getCentro(), centroId, "Proveedor no encontrado");

        MetodoPago metodoPago = parseMetodoPago(request.metodoPago());
        boolean efectivoDeCaja = metodoPago == MetodoPago.EFECTIVO && Boolean.TRUE.equals(request.efectivoDeCaja());

        Compra compra = new Compra();
        compra.setCentro(centroRepository.getReferenceById(centroId));
        compra.setProveedor(proveedor);
        compra.setEstado(EstadoCompra.PENDIENTE); // registrada y pagada, pendiente de recibir
        compra.setFechaPlaneada(request.fechaPlaneada());
        compra.setNotas(request.notas());
        compra.setMetodoPago(metodoPago);
        compra.setEfectivoDeCaja(metodoPago == MetodoPago.EFECTIVO ? efectivoDeCaja : null);

        BigDecimal total = BigDecimal.ZERO;
        for (var itemReq : request.items()) {
            Sucursal sucursal = sucursalRepository.findById(itemReq.sucursalId())
                    .orElseThrow(() -> new ResourceNotFoundException("Sucursal no encontrada"));
            AlcanceCentro.exigir(sucursal.getCentro(), centroId, "Sucursal no encontrada");
            // Un encargado solo registra compras para las sucursales que puede operar; el
            // dueno/supervisor (sin restriccion) puede para cualquiera del centro.
            if (!tenantScope.sucursalPermite(actor, sucursal.getId())) {
                throw new IllegalStateException("No puedes registrar compras para la sucursal \"" + sucursal.getNombre() + "\"");
            }

            CompraItem item = new CompraItem();
            item.setCompra(compra);
            item.setSucursal(sucursal);
            if (itemReq.articuloId() != null) {
                ArticuloInventario articulo = articuloRepository.findById(itemReq.articuloId())
                        .orElseThrow(() -> new ResourceNotFoundException("Articulo no encontrado"));
                AlcanceCentro.exigir(articulo.getCentro(), centroId, "Articulo no encontrado");
                if (articulo.getSucursal() == null || !articulo.getSucursal().getId().equals(sucursal.getId())) {
                    throw new IllegalArgumentException("El articulo \"" + articulo.getNombre()
                            + "\" no pertenece a la sucursal seleccionada");
                }
                item.setArticulo(articulo);
            }
            item.setDescripcion(itemReq.descripcion());
            item.setCantidad(itemReq.cantidad());
            item.setCostoUnitario(itemReq.costoUnitario());
            compra.getItems().add(item);
            total = total.add(itemReq.costoUnitario().multiply(BigDecimal.valueOf(itemReq.cantidad())));
        }
        compra.setTotal(total);

        // Pago con efectivo de una caja: se valida/registra ANTES de guardar la compra, para que el
        // GASTO afecte el corte (y falle aqui si no hay corte abierto o no alcanza el efectivo).
        if (efectivoDeCaja) {
            if (request.cajaId() == null) throw new IllegalArgumentException("Elige la caja de la que sale el efectivo");
            CajaRegistradora caja = cajaRegistradoraRepository.findById(request.cajaId())
                    .orElseThrow(() -> new ResourceNotFoundException("Caja no encontrada"));
            AlcanceCentro.exigir(caja.getCentro(), centroId, "Caja no encontrada");
            // No se puede tomar efectivo de la caja de una sucursal que el actor no opera.
            if (!tenantScope.sucursalPermite(actor, caja.getSucursal() != null ? caja.getSucursal().getId() : null)) {
                throw new IllegalStateException("No puedes usar el efectivo de una caja de otra sucursal");
            }
            compra.setCaja(caja);
        }
        compra = compraRepository.save(compra);

        registrarEgresoDeCompra(actor, compra, metodoPago, efectivoDeCaja, proveedor);
        return toDto(compra);
    }

    /** Registra el gasto de la compra segun el origen del dinero elegido al registrarla. */
    private void registrarEgresoDeCompra(Usuario actor, Compra compra, MetodoPago metodoPago,
                                         boolean efectivoDeCaja, Proveedor proveedor) {
        Long centroId = compra.getCentro().getId();
        CategoriaMovimiento categoria = categoriaMovimientoRepository
                .findByCentroIdAndNombreAndTipo(centroId, "Material", TipoMovimiento.EGRESO).orElse(null);
        String descripcion = "Compra #" + compra.getId() + " a " + proveedor.getNombre();

        if (efectivoDeCaja) {
            // GASTO dentro del corte abierto de la caja: genera su egreso en el libro Y afecta el corte
            // (valida que haya efectivo suficiente -> el corte debe cuadrar con este gasto).
            CorteCaja corte = corteCajaRepository
                    .findFirstByCajaRegistradoraIdAndEstado(compra.getCaja().getId(), EstadoCorteCaja.ABIERTO)
                    .orElseThrow(() -> new IllegalStateException("La caja \"" + compra.getCaja().getNombre()
                            + "\" no tiene un corte abierto: no se puede pagar la compra con su efectivo"));
            MovimientoEfectivoRequest req = new MovimientoEfectivoRequest("GASTO", compra.getTotal(), descripcion,
                    null, null, null, null, null, categoria != null ? categoria.getId() : null, null, null, null);
            movimientoEfectivoService.registrarEnCorte(corte.getId(), req, actor);
        } else if (categoria != null) {
            // Dinero propio (efectivo externo) o transferencia/tarjeta: egreso en el libro de Caja, sin
            // afectar ninguna caja, pero visible en reportes (rentabilidad del negocio).
            MovimientoFinanciero mf = new MovimientoFinanciero();
            mf.setCentro(compra.getCentro());
            mf.setCategoria(categoria);
            mf.setTipo(TipoMovimiento.EGRESO);
            mf.setMonto(compra.getTotal());
            mf.setMetodoPago(metodoPago);
            mf.setDescripcion(descripcion);
            mf.setProveedor(proveedor);
            mf.setCompra(compra);
            mf.setRegistradoPor(actor);
            mf.setEstadoAprobacion(EstadoAprobacion.APROBADO);
            mf.setResueltoPor(actor);
            mf.setResueltoEn(LocalDateTime.now());
            movimientoFinancieroRepository.save(mf);
        }
    }

    /**
     * Marca la compra como recibida del proveedor (informativo). NO toca el inventario ni la caja:
     * el stock solo sube cuando el encargado del inventario ingresa las cantidades recibidas por
     * sucursal (ver {@link #ingresar}). Al pasar a REALIZADA, sus lineas aparecen en Inventario
     * como "faltantes por ingresar".
     */
    @Transactional
    public CompraDto recibir(Long id, Usuario actor) {
        Compra compra = bloqueoFilas.bloquear(Compra.class, id, "Compra no encontrada");
        AlcanceCentro.exigir(compra.getCentro(), tenantScope.scopeId(actor), "Compra no encontrada");
        if (compra.getEstado() == EstadoCompra.RECIBIDA || compra.getEstado() == EstadoCompra.REALIZADA) {
            return toDto(compra);
        }
        if (compra.getEstado() == EstadoCompra.CANCELADA) {
            throw new IllegalStateException("La compra esta cancelada");
        }

        compra.setEstado(EstadoCompra.REALIZADA);
        compra.setFechaRealizada(LocalDate.now());
        compra.setRecibidaEn(LocalDateTime.now());
        return toDto(compraRepository.save(compra));
    }

    /** Compatibilidad con el endpoint anterior: "marcar realizada" = recibir (informativo). */
    @Transactional
    public CompraDto marcarRealizada(Long id, Usuario actor) {
        return recibir(id, actor);
    }

    /**
     * Lineas de compra pendientes de ingresar al inventario: compras REALIZADA con cantidad aun por
     * ingresar. Se acotan a las sucursales que el actor puede ver (la activa, o todas las del centro
     * para un supervisor/dueno sin sucursal seleccionada).
     */
    @Transactional(readOnly = true)
    public List<FaltanteIngresarDto> faltantesPorIngresar(Usuario actor, Long sucursalIdFiltro) {
        Long centroId = tenantScope.scopeId(actor);
        Long sucursalId = tenantScope.sucursalActivaId(actor);
        if (sucursalId == null) sucursalId = sucursalIdFiltro; // supervisor/dueno sin sucursal fija
        return compraItemRepository.faltantesPorIngresar(centroId, EstadoCompra.REALIZADA, sucursalId).stream()
                .map(i -> new FaltanteIngresarDto(
                        i.getId(), i.getCompra().getId(), i.getCompra().getProveedor().getNombre(),
                        i.getSucursal() != null ? i.getSucursal().getId() : null,
                        i.getSucursal() != null ? i.getSucursal().getNombre() : null,
                        i.getArticulo() != null ? i.getArticulo().getId() : null,
                        i.getDescripcion(), i.getCantidad(), i.getCantidadIngresada(),
                        i.getCantidad() - i.getCantidadIngresada(), i.getCostoUnitario(),
                        i.getCompra().getFechaRealizada()))
                .toList();
    }

    /**
     * Ingresa al inventario la cantidad realmente recibida de una linea de compra: suma el stock de
     * la sucursal (crea el articulo si la linea era de un articulo nuevo), registra el
     * MovimientoInventario ENTRADA y acumula lo ingresado. La cantidad puede ser menor al pendiente
     * (ingreso en tandas) o mayor. Cuando todas las lineas de la compra quedan ingresadas, la compra
     * pasa a RECIBIDA. No toca la caja ni el libro financiero (el dinero ya se registro al crear).
     */
    @Transactional
    public FaltanteIngresarDto ingresar(Usuario actor, Long itemId, int cantidad, String razon) {
        if (cantidad <= 0) throw new IllegalArgumentException("La cantidad a ingresar debe ser mayor a cero");
        CompraItem item = bloqueoFilas.bloquear(CompraItem.class, itemId, "Linea de compra no encontrada");
        Compra compra = item.getCompra();
        AlcanceCentro.exigir(compra.getCentro(), tenantScope.scopeId(actor), "Linea de compra no encontrada");
        if (compra.getEstado() != EstadoCompra.REALIZADA) {
            throw new IllegalStateException("Esta compra no esta pendiente de ingresar al inventario");
        }
        if (item.getSucursal() == null) {
            throw new IllegalStateException("La linea no tiene sucursal asignada; no se puede ingresar al inventario");
        }
        if (!tenantScope.sucursalPermite(actor, item.getSucursal().getId())) {
            throw new IllegalStateException("No puedes ingresar inventario en esta sucursal");
        }

        ArticuloInventario articulo;
        int anterior;
        if (item.getArticulo() != null) {
            articulo = bloqueoFilas.bloquear(ArticuloInventario.class, item.getArticulo().getId(), "Articulo no encontrado");
            anterior = articulo.getStock();
            articulo.setStock(anterior + cantidad);
        } else {
            // Articulo nuevo: se crea en la sucursal de la linea con lo recibido. El usuario de
            // inventario puede completar despues sus datos (precio de venta, categoria, etc.).
            articulo = new ArticuloInventario();
            articulo.setCentro(compra.getCentro());
            articulo.setSucursal(item.getSucursal());
            articulo.setNombre(item.getDescripcion());
            articulo.setCosto(item.getCostoUnitario());
            articulo.setStock(cantidad);
            anterior = 0;
            item.setArticulo(articulo); // deja la linea ligada al articulo creado
        }
        articuloRepository.save(articulo);

        MovimientoInventario mov = new MovimientoInventario();
        mov.setArticulo(articulo);
        mov.setTipo(TipoMovimientoInventario.ENTRADA);
        mov.setStockAnterior(anterior);
        mov.setStockNuevo(articulo.getStock());
        mov.setRazon((razon != null && !razon.isBlank()) ? razon.trim()
                : "Compra #" + compra.getId() + " a " + compra.getProveedor().getNombre());
        mov.setRegistradoPor(actor);
        movimientoInventarioRepository.save(mov);

        item.setCantidadIngresada(item.getCantidadIngresada() + cantidad);
        compraItemRepository.save(item);

        // Si ya no queda nada pendiente en ninguna linea, la compra queda totalmente ingresada.
        boolean todoIngresado = compra.getItems().stream()
                .allMatch(l -> l.getCantidadIngresada() >= l.getCantidad());
        if (todoIngresado) {
            compra.setEstado(EstadoCompra.RECIBIDA);
            compraRepository.save(compra);
        }

        return new FaltanteIngresarDto(
                item.getId(), compra.getId(), compra.getProveedor().getNombre(),
                item.getSucursal().getId(), item.getSucursal().getNombre(),
                articulo.getId(), item.getDescripcion(), item.getCantidad(), item.getCantidadIngresada(),
                item.getCantidad() - item.getCantidadIngresada(), item.getCostoUnitario(),
                compra.getFechaRealizada());
    }

    private MetodoPago parseMetodoPago(String valor) {
        try {
            MetodoPago m = MetodoPago.valueOf(valor);
            if (m == MetodoPago.CREDITO) throw new IllegalArgumentException();
            return m;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Metodo de pago invalido para una compra");
        }
    }

    public CompraDto toDto(Compra c) {
        return new CompraDto(
                c.getId(), c.getProveedor().getId(), c.getProveedor().getNombre(), c.getEstado().name(),
                c.getFechaPlaneada(), c.getFechaRealizada(), c.getTotal(), c.getNotas(),
                c.getMetodoPago() != null ? c.getMetodoPago().name() : null,
                c.getEfectivoDeCaja(),
                c.getCaja() != null ? c.getCaja().getId() : null,
                c.getCaja() != null ? c.getCaja().getNombre() : null,
                c.getItems().stream().map(i -> new CompraDto.CompraItemDto(
                        i.getId(), i.getArticulo() != null ? i.getArticulo().getId() : null,
                        i.getSucursal() != null ? i.getSucursal().getId() : null,
                        i.getSucursal() != null ? i.getSucursal().getNombre() : null,
                        i.getDescripcion(), i.getCantidad(), i.getCantidadIngresada(), i.getCostoUnitario()
                )).toList()
        );
    }
}
