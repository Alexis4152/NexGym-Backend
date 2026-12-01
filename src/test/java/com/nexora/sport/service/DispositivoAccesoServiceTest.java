package com.nexora.sport.service;

import com.nexora.sport.dto.KioscoDtos.DispositivoRequest;
import com.nexora.sport.dto.KioscoDtos.VinculacionDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.DispositivoAccesoRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Vinculacion y seguridad de los dispositivos de acceso. */
class DispositivoAccesoServiceTest {

    private DispositivoAccesoRepository repo;
    private SucursalRepository sucursalRepository;
    private TenantScope tenantScope;
    private DispositivoAccesoService service;
    private Centro centro;
    private Sucursal sucursal;
    private Usuario admin;

    @BeforeEach
    void setUp() {
        repo = mock(DispositivoAccesoRepository.class);
        sucursalRepository = mock(SucursalRepository.class);
        tenantScope = mock(TenantScope.class, Mockito.withSettings().strictness(Strictness.LENIENT));
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(tenantScope.isAdminOSuperior(any())).thenReturn(true);
        when(tenantScope.sucursalPermite(any(), any())).thenReturn(true);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        centro = new Centro();
        centro.setId(1L);
        centro.setNombre("Gym");
        sucursal = new Sucursal();
        sucursal.setId(2L);
        sucursal.setNombre("Centro");
        sucursal.setCentro(centro);
        when(sucursalRepository.findById(2L)).thenReturn(Optional.of(sucursal));
        admin = new Usuario();
        admin.setId(5L);
        service = new DispositivoAccesoService(repo, sucursalRepository, tenantScope);
    }

    @Test
    void alCrearloDaUnCodigoDeVinculacion() {
        var dto = service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, null));
        assertNotNull(dto.codigoVinculacion());
        assertEquals(8, dto.codigoVinculacion().length());
        assertFalse(dto.vinculado());
        assertEquals("PANTALLA", dto.tipoControl());
        assertEquals("LECTOR", dto.modoLectura());
    }

    @Test
    void elModoDeLecturaLlegaALaPantalla() {
        service.crear(admin, new DispositivoRequest("Entrada", 2L, null, "CAMARA", null));
        DispositivoAcceso d = pendiente("ABCD2345", LocalDateTime.now().plusMinutes(10));
        d.setModoLectura(ModoLectura.CAMARA);
        assertEquals("CAMARA", service.vincular("ABCD2345").info().modoLectura());
    }

    @Test
    void soloUnAdministradorLosConfigura() {
        when(tenantScope.isAdminOSuperior(any())).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, null)));
    }

    @Test
    void noSeCreaEnLaSucursalDeOtroCentro() {
        Centro otro = new Centro();
        otro.setId(9L);
        sucursal.setCentro(otro);
        assertThrows(ResourceNotFoundException.class, () -> service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, null)));
    }

    @Test
    void vincularGuardaSoloElHashDelTokenYConsumeElCodigo() {
        DispositivoAcceso d = pendiente("ABCD2345", LocalDateTime.now().plusMinutes(10));
        VinculacionDto v = service.vincular(" abcd-2345 ");
        assertNotNull(v.token());
        assertEquals(DispositivoAccesoService.hash(v.token()), d.getTokenHash());
        assertNotEquals(v.token(), d.getTokenHash());
        assertNull(d.getCodigoVinculacion());
        assertEquals("Centro", v.info().sucursalNombre());
    }

    @Test
    void codigoVencidoNoVincula() {
        pendiente("ABCD2345", LocalDateTime.now().minusMinutes(1));
        assertThrows(IllegalArgumentException.class, () -> service.vincular("ABCD2345"));
    }

    @Test
    void tokenDesconocidoNoAutentica() {
        assertThrows(DispositivoAccesoService.DispositivoNoVinculadoException.class, () -> service.autenticar("nada"));
        assertThrows(DispositivoAccesoService.DispositivoNoVinculadoException.class, () -> service.autenticar(null));
    }

    @Test
    void conSucursalDesactivadaElDispositivoDejaDeFuncionar() {
        DispositivoAcceso d = dispositivo();
        sucursal.setActivo(false);
        when(repo.findByTokenHashAndActivoTrue(DispositivoAccesoService.hash("tok"))).thenReturn(Optional.of(d));
        assertThrows(DispositivoAccesoService.DispositivoNoVinculadoException.class, () -> service.autenticar("tok"));
    }

    @Test
    void nuevoCodigoDesvinculaLaPantallaAnterior() {
        DispositivoAcceso d = dispositivo();
        d.setTokenHash("hash-viejo");
        when(repo.findById(3L)).thenReturn(Optional.of(d));
        var dto = service.regenerarCodigo(admin, 3L);
        assertNull(d.getTokenHash());
        assertNotNull(dto.codigoVinculacion());
    }

    @Test
    void revocarLoDejaInactivoYSinToken() {
        DispositivoAcceso d = dispositivo();
        d.setTokenHash("hash");
        when(repo.findById(3L)).thenReturn(Optional.of(d));
        service.revocar(admin, 3L);
        assertFalse(d.isActivo());
        assertNull(d.getTokenHash());
    }

    @Test
    void noSeAdministraElDispositivoDeOtroCentro() {
        DispositivoAcceso d = dispositivo();
        Centro otro = new Centro();
        otro.setId(9L);
        d.setCentro(otro);
        when(repo.findById(3L)).thenReturn(Optional.of(d));
        assertThrows(ResourceNotFoundException.class, () -> service.revocar(admin, 3L));
    }

    // ---------------------------------------------------------------- enlace propio (p. ej. /plaza)

    @Test
    void sinEnlaceSeTomaDelNombreDeLaSucursal() {
        sucursal.setNombre("Plaza Norte");
        when(repo.findByEnlace("plaza-norte")).thenReturn(Optional.of(dispositivoCon(99L, "plaza-norte")));
        var dto = service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, null));
        assertEquals("plaza-norte-2", dto.enlace(), "si ya esta tomado, se le agrega un numero");
    }

    @Test
    void elEnlaceSeNormaliza() {
        var dto = service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, "  Gym Plaza Ñu  "));
        assertEquals("gym-plaza-nu", dto.enlace());
    }

    @Test
    void noPuedeLlamarseComoUnaPaginaDelSistema() {
        assertThrows(IllegalArgumentException.class,
                () -> service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, "ventas")));
        assertThrows(IllegalArgumentException.class,
                () -> service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, "ab")));
    }

    @Test
    void elEnlaceDeOtraPantallaNoSePuedeRepetir() {
        when(repo.findByEnlace("plaza")).thenReturn(Optional.of(dispositivoCon(99L, "plaza")));
        assertThrows(IllegalArgumentException.class,
                () -> service.crear(admin, new DispositivoRequest("Entrada", 2L, null, null, "plaza")));
    }

    @Test
    void elCodigoTieneQueSerDeLaPantallaDelEnlace() {
        DispositivoAcceso d = pendiente("ABCD2345", LocalDateTime.now().plusMinutes(10));
        d.setEnlace("plaza");
        assertThrows(IllegalArgumentException.class, () -> service.vincular("ABCD2345", "centro-sur"));
        assertNotNull(service.vincular("ABCD2345", "plaza").token());
    }

    @Test
    void alDarDeBajaElEnlaceQuedaLibre() {
        DispositivoAcceso d = dispositivo();
        d.setEnlace("plaza");
        when(repo.findById(3L)).thenReturn(Optional.of(d));
        service.revocar(admin, 3L);
        assertNull(d.getEnlace());
    }

    private DispositivoAcceso dispositivoCon(Long id, String enlace) {
        DispositivoAcceso d = dispositivo();
        d.setId(id);
        d.setEnlace(enlace);
        return d;
    }

    private DispositivoAcceso dispositivo() {
        DispositivoAcceso d = new DispositivoAcceso();
        d.setId(3L);
        d.setNombre("Entrada");
        d.setCentro(centro);
        d.setSucursal(sucursal);
        return d;
    }

    private DispositivoAcceso pendiente(String codigo, LocalDateTime expira) {
        DispositivoAcceso d = dispositivo();
        d.setCodigoVinculacion(codigo);
        d.setCodigoExpiraEn(expira);
        when(repo.findByCodigoVinculacionAndActivoTrue(codigo)).thenReturn(Optional.of(d));
        return d;
    }
}
