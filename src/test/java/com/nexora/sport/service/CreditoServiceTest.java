package com.nexora.sport.service;

import com.nexora.sport.dto.CreditoDtos.AbonoRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Creditos (fiado): QR obligatorio, limite de deuda, abonos y modulo por centro. */
class CreditoServiceTest {

    private static final String QR = "11111111-2222-3333-4444-555555555555";

    private MovimientoCreditoRepository movimientoRepository;
    private AlumnoRepository alumnoRepository;
    private CorteCajaRepository corteRepository;
    private CajaService cajaService;
    private CreditoService service;
    private Centro centro;
    private Alumno alumno;
    private Usuario cajero;

    @BeforeEach
    void setUp() {
        movimientoRepository = mock(MovimientoCreditoRepository.class);
        alumnoRepository = mock(AlumnoRepository.class);
        CentroRepository centroRepository = mock(CentroRepository.class);
        corteRepository = mock(CorteCajaRepository.class);
        UsuarioRepository usuarioRepository = mock(UsuarioRepository.class);
        cajaService = mock(CajaService.class);
        BloqueoFilas bloqueoFilas = mock(BloqueoFilas.class);
        TenantScope tenantScope = mock(TenantScope.class, Mockito.withSettings().strictness(Strictness.LENIENT));
        service = new CreditoService(movimientoRepository, alumnoRepository, centroRepository, corteRepository, usuarioRepository,
                cajaService, mock(CancelacionEnCaja.class), tenantScope, bloqueoFilas);

        centro = new Centro();
        centro.setId(1L);
        centro.setCreditosActivo(true);
        alumno = new Alumno();
        alumno.setId(7L);
        alumno.setNombre("Ana");
        centro.setApartadosPagoTarjeta(true);
        alumno.setTelefono("5553010010");
        alumno.setCentro(centro);
        alumno.setCodigoQr(QR);
        alumno.setCreditoAutorizado(true);
        Rol rol = new Rol();
        rol.setNivel(NivelJerarquia.OPERATIVO);
        rol.setPermisos(new HashSet<>(Set.of(Permiso.CREDITOS_OTORGAR, Permiso.CREDITOS_COBRAR)));
        cajero = new Usuario();
        cajero.setId(5L);
        cajero.setRol(rol);

        when(movimientoRepository.saldo(7L)).thenReturn(BigDecimal.ZERO);
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(centroRepository.findById(1L)).thenReturn(Optional.of(centro));
        when(alumnoRepository.findByCodigoQrAndDeletedAtIsNull(QR)).thenReturn(Optional.of(alumno));
        when(alumnoRepository.findById(7L)).thenReturn(Optional.of(alumno));
        when(bloqueoFilas.bloquear(eq(Alumno.class), eq(7L), anyString())).thenReturn(alumno);
        when(movimientoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        MovimientoFinanciero ingreso = new MovimientoFinanciero();
        ingreso.setId(50L);
        when(cajaService.registrarIngresoAbonoCredito(any(), any(), any(), any(), any(), any(), any())).thenReturn(ingreso);
    }

    @Test
    void sinElModuloActivoNoSeVendeACredito() {
        centro.setCreditosActivo(false);
        assertThrows(IllegalStateException.class, () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("100"), null));
    }

    @Test
    void sinQrNoHayCredito() {
        assertThrows(IllegalArgumentException.class, () -> service.validarVenta(cajero, "  ", null, null, new BigDecimal("100"), null));
    }

    @Test
    void unQrDeOtroCentroNoSirve() {
        Centro otro = new Centro();
        otro.setId(9L);
        alumno.setCentro(otro);
        assertThrows(ResourceNotFoundException.class, () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("100"), null));
    }

    @Test
    void elLimiteCuentaLoQueYaDebeYLoQueDeja() {
        centro.setCreditoLimiteAlumno(new BigDecimal("500"));
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("400"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("200"), null));
        assertTrue(e.getMessage().contains("límite"));
        // Si deja 100, queda en 500: justo el limite.
        assertEquals(alumno, service.validarVenta(cajero, QR, null, null, new BigDecimal("200"), new BigDecimal("100")));
    }

    @Test
    void sinCreditoAutorizadoSeMandaConElAdministradorAntesDeVerLaDeuda() {
        alumno.setCreditoAutorizado(false);
        centro.setCreditoLimiteAlumno(new BigDecimal("500"));
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("900"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("10"), null));
        assertTrue(e.getMessage().contains("administrador"));
    }

    @Test
    void alLlegarAlLimiteTieneQueAbonarAunqueDejeTodoPagado() {
        centro.setCreditoLimiteAlumno(new BigDecimal("500"));
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("500"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("10"), new BigDecimal("10")));
        assertTrue(e.getMessage().contains("abonar"));
    }

    @Test
    void elInteresDeLaCompraCuentaParaElLimite() {
        centro.setCreditoLimiteAlumno(new BigDecimal("500"));
        centro.setCreditoInteresVenta(new BigDecimal("10"));
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("400"));
        assertThrows(IllegalStateException.class, () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("100"), null));
        assertEquals(alumno, service.validarVenta(cajero, QR, null, null, new BigDecimal("90"), null));
        assertEquals(new BigDecimal("9.00"), service.interesDeVenta(centro, new BigDecimal("90")));
    }

    @Test
    void soloQuienTienePermisoAutorizaCreditos() {
        assertThrows(IllegalStateException.class, () -> service.autorizar(cajero, 7L, false));
        cajero.getRol().getPermisos().add(Permiso.CREDITOS_AUTORIZAR);
        assertFalse(service.autorizar(cajero, 7L, false).autorizado());
    }

    @Test
    void conLaTarjetaApagadaNoSeAbonaConTarjeta() {
        centro.setApartadosPagoTarjeta(false);
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("300"));
        assertThrows(IllegalStateException.class,
                () -> service.abonar(cajero, 7L, new AbonoRequest(new BigDecimal("100"), "TARJETA", null, null)));
    }

    @Test
    void sinQrNecesitaTelefonoRegistrado() {
        alumno.setTelefono(null);
        var e = assertThrows(IllegalArgumentException.class, () -> service.validarVenta(cajero, null, 7L, true, new BigDecimal("100"), null));
        assertTrue(e.getMessage().contains("no tiene tel"));
    }

    @Test
    void sinQrSoloSiSeValidoSuIdentificacion() {
        BigDecimal cien = new BigDecimal("100");
        assertThrows(IllegalArgumentException.class, () -> service.validarVenta(cajero, null, 7L, null, cien, null));
        assertThrows(IllegalArgumentException.class, () -> service.validarVenta(cajero, null, 7L, false, cien, null));
        assertEquals(alumno, service.validarVenta(cajero, null, 7L, true, cien, null));
    }

    @Test
    void conIdentificacionNoSeSaltaElCreditoAutorizadoNiElCentro() {
        BigDecimal cien = new BigDecimal("100");
        alumno.setCreditoAutorizado(false);
        assertThrows(IllegalStateException.class, () -> service.validarVenta(cajero, null, 7L, true, cien, null));
        alumno.setCreditoAutorizado(true);
        Centro otro = new Centro();
        otro.setId(9L);
        alumno.setCentro(otro);
        assertThrows(ResourceNotFoundException.class, () -> service.validarVenta(cajero, null, 7L, true, cien, null));
    }

    @Test
    void loQueDejaNoPasaDelTotal() {
        assertThrows(IllegalArgumentException.class,
                () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("100"), new BigDecimal("150")));
    }

    @Test
    void sinPermisoNoSeOtorga() {
        cajero.getRol().setPermisos(new HashSet<>());
        assertThrows(IllegalStateException.class, () -> service.validarVenta(cajero, QR, null, null, new BigDecimal("100"), null));
    }

    @Test
    void elAbonoNoPasaDeLaDeuda() {
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("300"));
        assertThrows(IllegalArgumentException.class,
                () -> service.abonar(cajero, 7L, new AbonoRequest(new BigDecimal("301"), "TARJETA", null, null)));
    }

    @Test
    void cualquierAbonoPideCorteAbierto() {
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("300"));
        when(corteRepository.findFirstByUsuarioIdAndEstado(5L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.empty());
        for (String metodo : new String[]{"EFECTIVO", "TARJETA", "TRANSFERENCIA"}) {
            assertThrows(IllegalStateException.class,
                    () -> service.abonar(cajero, 7L, new AbonoRequest(new BigDecimal("100"), metodo, new BigDecimal("100"), null)));
        }
    }

    @Test
    void abonoEnEfectivoEntraAlCorteYGeneraIngreso() {
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("300"));
        CorteCaja corte = new CorteCaja();
        corte.setId(20L);
        when(corteRepository.findFirstByUsuarioIdAndEstado(5L, EstadoCorteCaja.ABIERTO)).thenReturn(Optional.of(corte));
        var dto = service.abonar(cajero, 7L, new AbonoRequest(new BigDecimal("100"), "EFECTIVO", new BigDecimal("200"), null));
        assertEquals("ABONO", dto.tipo());
        assertEquals(20L, dto.corteCajaId());
        assertEquals(0, new BigDecimal("100").compareTo(dto.cambio()));
        verify(cajaService).registrarIngresoAbonoCredito(eq(1L), eq(new BigDecimal("100")), eq(MetodoPago.EFECTIVO), anyString(), any(), any(), eq(alumno));
    }

    @Test
    void soloSeAbonaConEfectivoTarjetaOTransferencia() {
        when(movimientoRepository.saldo(7L)).thenReturn(new BigDecimal("300"));
        assertThrows(IllegalArgumentException.class,
                () -> service.abonar(cajero, 7L, new AbonoRequest(new BigDecimal("100"), "CREDITO", null, null)));
    }
}
