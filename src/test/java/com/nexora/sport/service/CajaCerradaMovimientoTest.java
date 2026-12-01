package com.nexora.sport.service;

import com.nexora.sport.dto.MovimientoEfectivoRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Movimientos con la caja cerrada: el cajero que la recibe registra gastos y retiros (DemoPV 2.0.0, seccion 32). */
class CajaCerradaMovimientoTest {

    private TenantScope tenantScope;
    private CajaService cajaService;
    private MailService mailService;
    private MovimientoEfectivoService service;
    private CajaRegistradora caja;
    private Usuario cajero;
    private Usuario admin;

    @BeforeEach
    void setUp() {
        CorteCajaRepository corteRepository = mock(CorteCajaRepository.class);
        CajaRegistradoraRepository cajaRepository = mock(CajaRegistradoraRepository.class);
        MovimientoEfectivoRepository movimientoRepository = mock(MovimientoEfectivoRepository.class);
        UsuarioRepository usuarioRepository = mock(UsuarioRepository.class);
        BloqueoFilas bloqueoFilas = mock(BloqueoFilas.class);
        DestinatariosReporteCajaService destinatarios = mock(DestinatariosReporteCajaService.class);
        tenantScope = mock(TenantScope.class, Mockito.withSettings().strictness(Strictness.LENIENT));
        cajaService = mock(CajaService.class);
        mailService = mock(MailService.class);
        service = new MovimientoEfectivoService(corteRepository, cajaRepository, movimientoRepository, usuarioRepository,
                mock(CalculadoraCorte.class), cajaService, mock(FileStorageService.class), tenantScope, bloqueoFilas,
                mock(ReembolsoRepository.class), mailService, destinatarios);

        Centro centro = new Centro();
        centro.setId(1L);
        centro.setNombre("Gym");
        Sucursal sucursal = new Sucursal();
        sucursal.setId(3L);
        sucursal.setNombre("Centro");
        caja = new CajaRegistradora();
        caja.setId(7L);
        caja.setNombre("Caja 1");
        caja.setCentro(centro);
        caja.setSucursal(sucursal);
        caja.setMontoPendiente(new BigDecimal("1000"));

        Rol operativo = new Rol();
        operativo.setNivel(NivelJerarquia.OPERATIVO);
        operativo.setPermisos(new java.util.HashSet<>(Set.of(Permiso.CAJA_ABRIR)));
        cajero = new Usuario();
        cajero.setId(5L);
        cajero.setNombre("Ana");
        cajero.setRol(operativo);
        Rol encargado = new Rol();
        encargado.setNivel(NivelJerarquia.ADMIN);
        admin = new Usuario();
        admin.setId(6L);
        admin.setNombre("Luis");
        admin.setRol(encargado);

        when(bloqueoFilas.bloquear(eq(CajaRegistradora.class), eq(7L), anyString())).thenReturn(caja);
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(tenantScope.isAdminOSuperior(admin)).thenReturn(true);
        when(tenantScope.sucursalPermite(any(), any())).thenReturn(true);
        when(corteRepository.findFirstByCajaRegistradoraIdAndEstado(7L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.empty());
        when(movimientoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(usuarioRepository.getReferenceById(5L)).thenReturn(cajero);
        when(usuarioRepository.getReferenceById(6L)).thenReturn(admin);
        MovimientoFinanciero egreso = new MovimientoFinanciero();
        egreso.setId(99L);
        when(cajaService.registrarEgresoDeCorte(any(), any(), any(), any(), any(), any(), any())).thenReturn(egreso);
        when(destinatarios.correos(centro)).thenReturn(Set.of("dueno@gym.mx"));
    }

    @Test
    void elCajeroRegistraUnGastoAlRecibirYSeAvisaPorCorreo() {
        MovimientoEfectivo m = service.registrarConCajaCerrada(7L,
                req("GASTO", "200", "Garrafón", null, null, 4L, new BigDecimal("500")), cajero);
        assertEquals(TipoMovimientoEfectivo.GASTO, m.getTipo());
        assertEquals(99L, m.getMovimientoFinancieroId(), "el gasto tambien va al libro de Caja");
        assertNull(m.getRestanteContado(), "un cajero no fija lo contado");
        assertEquals(0, new BigDecimal("800").compareTo(caja.getMontoPendiente()));
        verify(mailService).send(any(), eq("dueno@gym.mx"), contains("Gasto"), contains("Garrafón"));
    }

    @Test
    void elCajeroNoAgregaEfectivo() {
        assertThrows(IllegalStateException.class,
                () -> service.registrarConCajaCerrada(7L, req("FONDO", "100", null, null, null, null, null), cajero));
    }

    @Test
    void sinPermisoDeAbrirCajaNoLaVe() {
        cajero.getRol().setPermisos(new java.util.HashSet<>());
        assertThrows(ResourceNotFoundException.class,
                () -> service.registrarConCajaCerrada(7L, req("GASTO", "100", "x", null, null, 4L, null), cajero));
    }

    @Test
    void conFinDeDiaElCajeroYaNoMueveLaCaja() {
        caja.setFinDia(true);
        caja.setUltimoFinDiaEn(LocalDateTime.now());
        assertThrows(IllegalStateException.class,
                () -> service.registrarConCajaCerrada(7L, req("RETIRO", "100", null, "BANCO", null, null, null), cajero));
    }

    @Test
    void destinoOtroPideEscribirlo() {
        assertThrows(IllegalStateException.class,
                () -> service.registrarConCajaCerrada(7L, req("RETIRO", "100", null, "OTRO", null, null, null), admin));
        MovimientoEfectivo m = service.registrarConCajaCerrada(7L, req("RETIRO", "100", null, "OTRO", "Pago a proveedor", null, null), admin);
        assertEquals("Pago a proveedor", m.getDestinoOtro());
        assertEquals("Pago a proveedor", m.getDestino().describir(m.getDestinoOtro()));
    }

    @Test
    void elAdministradorCuentaLoQueQuedaYNoSeAvisa() {
        service.registrarConCajaCerrada(7L, req("RETIRO", "100", null, "BANCO", null, null, new BigDecimal("850")), admin);
        assertEquals(0, new BigDecimal("850").compareTo(caja.getMontoPendiente()));
        verifyNoInteractions(mailService);
    }

    private static MovimientoEfectivoRequest req(String tipo, String monto, String concepto, String destino, String destinoOtro,
                                                 Long categoriaId, BigDecimal restanteContado) {
        return new MovimientoEfectivoRequest(tipo, new BigDecimal(monto), concepto, null, destino, null, null, null,
                categoriaId, restanteContado, null, destinoOtro);
    }
}
