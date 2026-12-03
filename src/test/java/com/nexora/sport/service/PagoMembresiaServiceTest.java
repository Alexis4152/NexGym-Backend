package com.nexora.sport.service;

import com.nexora.sport.dto.MovimientoFinancieroRequest;
import com.nexora.sport.dto.PagoMembresiaRequest;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Cobro de membresias: siempre con corte abierto, y en efectivo se puede recibir de mas (cambio). */
class PagoMembresiaServiceTest {

    private PagoMembresiaRepository pagoRepository;
    private CorteCajaRepository corteRepository;
    private CajaService cajaService;
    private PagoMembresiaService service;
    private CreditoService creditoService;
    private Membresia membresia;
    private Usuario cajero;
    private CorteCaja corte;

    @BeforeEach
    void setUp() {
        pagoRepository = mock(PagoMembresiaRepository.class);
        corteRepository = mock(CorteCajaRepository.class);
        cajaService = mock(CajaService.class);
        MembresiaRepository membresiaRepository = mock(MembresiaRepository.class);
        TenantScope tenantScope = mock(TenantScope.class);
        service = new PagoMembresiaService(pagoRepository, membresiaRepository, cajaService, tenantScope,
                mock(NotificacionService.class), mock(MovimientoFinancieroRepository.class), corteRepository,
                mock(CancelacionEnCaja.class), creditoService = mock(CreditoService.class));

        Centro centro = new Centro();
        centro.setId(1L);
        centro.setApartadosPagoTarjeta(true);
        MembresiaPlan plan = new MembresiaPlan();
        membresia = new Membresia();
        membresia.setId(3L);
        membresia.setCentro(centro);
        membresia.setPlan(plan);
        membresia.setEstado(EstadoMembresia.ACTIVA);
        membresia.setPrecioFinal(new BigDecimal("350"));
        cajero = new Usuario();
        cajero.setId(5L);
        corte = new CorteCaja();
        corte.setId(20L);

        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(membresiaRepository.findById(3L)).thenReturn(Optional.of(membresia));
        when(pagoRepository.sumValidoByMembresiaId(3L)).thenReturn(BigDecimal.ZERO);
        when(pagoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(corteRepository.findFirstByUsuarioIdAndEstado(5L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.of(corte));
    }

    @ParameterizedTest
    @ValueSource(strings = {"EFECTIVO", "TARJETA", "TRANSFERENCIA", "OTRO"})
    void sinCorteAbiertoNoSeCobraConNingunMetodo(String metodo) {
        when(corteRepository.findFirstByUsuarioIdAndEstado(5L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> pagar("350", metodo));
        verify(pagoRepository, never()).save(any());
        verifyNoInteractions(cajaService);
    }

    @Test
    void enEfectivoSeRecibeDeMasYSeGuardaElCambio() {
        pagar("500", "EFECTIVO");
        ArgumentCaptor<PagoMembresia> pago = ArgumentCaptor.forClass(PagoMembresia.class);
        verify(pagoRepository, atLeastOnce()).save(pago.capture());
        assertEquals(0, new BigDecimal("350").compareTo(pago.getValue().getMonto()));
        assertEquals(0, new BigDecimal("150").compareTo(pago.getValue().getCambio()));
        assertSame(corte, pago.getValue().getCorteCaja());
        verify(cajaService).registrarIngresoDeMembresia(eq(1L), any(), eq(new BigDecimal("350")), eq(MetodoPago.EFECTIVO), eq(cajero));
    }

    @Test
    void unPagoNormalNoPuedeSerACredito() {
        assertThrows(IllegalArgumentException.class, () -> pagar("350", "CREDITO"));
        verify(pagoRepository, never()).save(any());
    }

    @Test
    void loQueQuedaACreditoNoEntraACajaYAlCancelarseSaleDeSuCuenta() {
        Alumno alumno = new Alumno();
        PagoMembresia pago = service.registrarACredito(cajero, membresia, alumno, new BigDecimal("350"), true, "Renovación");
        assertNull(pago.getCorteCaja());
        assertNull(pago.getMovimientoFinanciero());
        verifyNoInteractions(cajaService);
        verify(creditoService).registrarMembresia(pago, alumno, true, "Renovación", cajero);

        pago.setId(9L);
        Rol rol = new Rol();
        rol.setPermisos(new java.util.HashSet<>(java.util.Set.of(Permiso.PAGOS_CANCELAR)));
        cajero.setRol(rol);
        when(pagoRepository.findById(9L)).thenReturn(Optional.of(pago));
        membresia.setAlumno(alumno);
        service.cancelarPago(cajero, 3L, 9L, "error");
        verify(creditoService).cancelarPorPagoMembresia(pago, cajero, "error");
    }

    @Test
    void conLaTarjetaApagadaNoSeCobraConTarjeta() {
        membresia.getCentro().setApartadosPagoTarjeta(false);
        assertThrows(IllegalStateException.class, () -> pagar("350", "TARJETA"));
        verify(pagoRepository, never()).save(any());
        pagar("350", "TRANSFERENCIA");
        verify(pagoRepository, atLeastOnce()).save(any());
    }

    @Test
    void otroYaNoSeCobra() {
        assertThrows(IllegalStateException.class, () -> pagar("350", "OTRO"));
        verify(pagoRepository, never()).save(any());
    }

    @Test
    void conTarjetaNoSePuedeCobrarDeMas() {
        assertThrows(IllegalArgumentException.class, () -> pagar("500", "TARJETA"));
    }

    @Test
    void unaMembresiaPagadaNoSeVuelveACobrar() {
        when(pagoRepository.sumValidoByMembresiaId(3L)).thenReturn(new BigDecimal("350"));
        assertThrows(IllegalStateException.class, () -> pagar("100", "EFECTIVO"));
    }

    @Test
    void unIngresoManualTambienPideCorteAbierto() {
        when(corteRepository.findFirstByUsuarioIdAndEstado(5L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.empty());
        CajaService caja = new CajaService(null, null, null, null, null, null, null, null, null, corteRepository);
        var req = new MovimientoFinancieroRequest(1L, BigDecimal.TEN, "TARJETA", null, null, null, null);
        assertThrows(IllegalStateException.class, () -> caja.registrarMovimiento(cajero, TipoMovimiento.INGRESO, req));
    }

    private void pagar(String monto, String metodo) {
        service.registrarPago(cajero, 3L, new PagoMembresiaRequest(new BigDecimal(monto), metodo));
    }
}
