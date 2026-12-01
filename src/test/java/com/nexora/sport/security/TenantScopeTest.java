package com.nexora.sport.security;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Aislamiento por centro y por sucursal: la base de toda la seguridad multi-tenant. */
class TenantScopeTest {

    private UsuarioRepository usuarioRepository;
    private TenantScope scope;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        scope = new TenantScope(usuarioRepository);
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void superAdminSinHeaderDebeElegirCentro() {
        Usuario sa = usuario(NivelJerarquia.SUPER_ADMIN, null);
        assertThrows(IllegalStateException.class, () -> scope.scopeId(sa));
    }

    @Test
    void superAdminConHeaderActuaSobreEseCentro() {
        request.addHeader(TenantScope.ACTING_CENTRO_HEADER, "7");
        assertEquals(7L, scope.scopeId(usuario(NivelJerarquia.SUPER_ADMIN, null)));
    }

    @Test
    void supervisorNoPuedeActuarSobreUnCentroQueNoAdministra() {
        Usuario dueno = usuario(NivelJerarquia.SUPERVISOR, centro(1L));
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(dueno));
        request.addHeader(TenantScope.ACTING_CENTRO_HEADER, "2");
        assertThrows(IllegalStateException.class, () -> scope.scopeId(dueno));
    }

    @Test
    void supervisorMultiCentroPuedeActuarSobreSuCentroAdicional() {
        Usuario dueno = usuario(NivelJerarquia.SUPERVISOR, centro(1L));
        dueno.getCentrosAdicionales().add(centro(2L));
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(dueno));
        request.addHeader(TenantScope.ACTING_CENTRO_HEADER, "2");
        assertEquals(2L, scope.scopeId(dueno));
    }

    @Test
    void adminIgnoraElHeaderDeCentroYSiempreQuedaEnElSuyo() {
        request.addHeader(TenantScope.ACTING_CENTRO_HEADER, "2");
        assertEquals(1L, scope.scopeId(usuario(NivelJerarquia.ADMIN, centro(1L))));
    }

    @Test
    void adminSinSucursalQuedaBloqueadoEnLugarDeVerTodas() {
        Usuario admin = usuario(NivelJerarquia.ADMIN, centro(1L));
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(admin));
        assertTrue(scope.sucursalesPermitidas(admin).isEmpty());
        assertThrows(IllegalStateException.class, () -> scope.sucursalActivaId(admin));
        assertFalse(scope.sucursalPermite(admin, 5L));
    }

    @Test
    void sucursalDesactivadaDejaDeContar() {
        Usuario admin = usuario(NivelJerarquia.ADMIN, centro(1L));
        Sucursal s = sucursal(5L, false);
        admin.setSucursal(s);
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(admin));
        assertFalse(scope.sucursalPermite(admin, 5L));
    }

    @Test
    void conVariasSucursalesNoAceptaUnHeaderDeSucursalAjena() {
        Usuario admin = usuario(NivelJerarquia.ADMIN, centro(1L));
        admin.setSucursal(sucursal(5L, true));
        admin.getSucursalesAdicionales().add(sucursal(6L, true));
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(admin));
        request.addHeader(TenantScope.ACTING_SUCURSAL_HEADER, "9");
        assertThrows(IllegalStateException.class, () -> scope.sucursalActivaId(admin));
    }

    @Test
    void conUnaSolaSucursalLaUsaSinHeader() {
        Usuario op = usuario(NivelJerarquia.OPERATIVO, centro(1L));
        op.setSucursal(sucursal(5L, true));
        when(usuarioRepository.findById(any())).thenReturn(Optional.of(op));
        assertEquals(5L, scope.sucursalActivaId(op));
        assertEquals(Set.of(5L), scope.sucursalesPermitidas(op));
    }

    @Test
    void headerNoNumericoSeIgnora() {
        request.addHeader(TenantScope.ACTING_CENTRO_HEADER, "1 or 1=1");
        assertThrows(IllegalStateException.class, () -> scope.scopeId(usuario(NivelJerarquia.SUPER_ADMIN, null)));
    }

    @Test
    void canManageCentroSoloSuCentroParaAdmin() {
        Usuario admin = usuario(NivelJerarquia.ADMIN, centro(1L));
        assertTrue(scope.canManageCentro(admin, 1L));
        assertFalse(scope.canManageCentro(admin, 2L));
    }

    static Usuario usuario(NivelJerarquia nivel, Centro centro) {
        Rol rol = new Rol();
        rol.setNivel(nivel);
        Usuario u = new Usuario();
        u.setId(100L);
        u.setRol(rol);
        u.setCentro(centro);
        return u;
    }

    static Centro centro(Long id) {
        Centro c = new Centro();
        c.setId(id);
        return c;
    }

    static Sucursal sucursal(Long id, boolean activa) {
        Sucursal s = new Sucursal();
        s.setId(id);
        s.setActivo(activa);
        return s;
    }
}
