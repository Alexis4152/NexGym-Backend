package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.CorteCajaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Cancelar un cobro: turno abierto (deja de contar) o turno cerrado (devolucion de la caja de quien cancela). */
class CancelacionEnCajaTest {

    private CorteCajaRepository corteRepository;
    private MovimientoEfectivoService movimientoService;
    private CalculadoraCorte calculadora;
    private BloqueoFilas bloqueoFilas;
    private CancelacionEnCaja cancelacion;
    private Usuario cajero;
    private Usuario otro;
    private CorteCaja corte;

    @BeforeEach
    void setUp() {
        corteRepository = mock(CorteCajaRepository.class);
        movimientoService = mock(MovimientoEfectivoService.class);
        calculadora = mock(CalculadoraCorte.class);
        bloqueoFilas = mock(BloqueoFilas.class);
        cancelacion = new CancelacionEnCaja(corteRepository, movimientoService, calculadora, bloqueoFilas);
        cajero = usuario(1L, "Ana");
        otro = usuario(2L, "Luis");
        corte = new CorteCaja();
        corte.setId(10L);
        corte.setUsuario(cajero);
        when(bloqueoFilas.bloquear(eq(CorteCaja.class), eq(10L), anyString())).thenReturn(corte);
        when(calculadora.efectivoEsperado(corte)).thenReturn(new BigDecimal("500"));
    }

    @Test
    void enSuTurnoAbiertoSoloDejaDeContar() {
        cancelacion.aplicar(corte, MetodoPago.EFECTIVO, new BigDecimal("200"), "x", cajero, 5L, null);
        verify(movimientoService, never()).registrarDevolucion(any(), any(), any(), any(), any(), any());
    }

    @Test
    void unCajeroNoCancelaCobrosDelTurnoDeOtro() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> cancelacion.aplicar(corte, MetodoPago.TARJETA, new BigDecimal("200"), "x", otro, 5L, null));
        assertTrue(e.getMessage().contains("Ana"));
    }

    @Test
    void unAdministradorSiCancelaEnElTurnoDeOtro() {
        when(movimientoService.esAdminDelCorte(corte, otro)).thenReturn(true);
        assertDoesNotThrow(() -> cancelacion.aplicar(corte, MetodoPago.EFECTIVO, new BigDecimal("200"), "x", otro, 5L, null));
    }

    @Test
    void siYaSeRetiroElEfectivoNoSeCancela() {
        assertThrows(IllegalStateException.class,
                () -> cancelacion.aplicar(corte, MetodoPago.EFECTIVO, new BigDecimal("600"), "x", cajero, 5L, null));
    }

    @Test
    void turnoCerradoEnEfectivoSaleDeLaCajaDeQuienCancela() {
        corte.setEstado(EstadoCorteCaja.CERRADO);
        CorteCaja mio = new CorteCaja();
        mio.setId(20L);
        when(corteRepository.findFirstByUsuarioIdAndEstado(2L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.of(mio));
        cancelacion.aplicar(corte, MetodoPago.EFECTIVO, new BigDecimal("150"), "Devolución venta #5", otro, 5L, null);
        verify(movimientoService).registrarDevolucion(mio, new BigDecimal("150"), "Devolución venta #5", otro, 5L, null);
    }

    @Test
    void turnoCerradoEnEfectivoSinCorteAbiertoNoSeCancela() {
        corte.setEstado(EstadoCorteCaja.CERRADO);
        when(corteRepository.findFirstByUsuarioIdAndEstado(2L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.empty());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> cancelacion.aplicar(corte, MetodoPago.EFECTIVO, new BigDecimal("150"), "x", otro, 5L, null));
        assertTrue(e.getMessage().contains("Abre tu corte"));
    }

    @Test
    void turnoCerradoConTarjetaNoMueveEfectivo() {
        corte.setEstado(EstadoCorteCaja.CERRADO);
        cancelacion.aplicar(corte, MetodoPago.TARJETA, new BigDecimal("150"), "x", otro, 5L, null);
        verifyNoInteractions(corteRepository);
        verify(movimientoService, never()).registrarDevolucion(any(), any(), any(), any(), any(), any());
    }

    @Test
    void sinCorteNoTocaNingunaCaja() {
        assertDoesNotThrow(() -> cancelacion.aplicar(null, MetodoPago.EFECTIVO, new BigDecimal("150"), "x", otro, null, 3L));
        verifyNoInteractions(bloqueoFilas);
    }

    private static Usuario usuario(Long id, String nombre) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setNombre(nombre);
        return u;
    }
}
