package com.nexora.sport.service;

import com.nexora.sport.dto.UsuarioRequest;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Alta de usuarios: hallazgos M11 (contrasena en log), B20 (mayusculas) y B21 (correo que no sale). */
class AltaUsuarioTest {

    private UsuarioRepository usuarioRepository;
    private RolRepository rolRepository;
    private MailService mailService;
    private RefreshTokenRepository refreshTokenRepository;
    private TenantScope tenantScope;
    private UsuarioService service;
    private Usuario actor;
    private Rol recepcion;
    private Centro centro;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        rolRepository = mock(RolRepository.class);
        mailService = mock(MailService.class);
        refreshTokenRepository = mock(RefreshTokenRepository.class);
        tenantScope = mock(TenantScope.class, Mockito.withSettings().strictness(Strictness.LENIENT));
        CentroRepository centroRepository = mock(CentroRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenAnswer(inv -> "hash:" + inv.getArgument(0));

        centro = new Centro();
        centro.setId(1L);
        centro.setNombre("Gym Centro");
        when(centroRepository.getReferenceById(1L)).thenReturn(centro);
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(tenantScope.sucursalPermite(any(), any())).thenReturn(true);

        Rol duenio = new Rol();
        duenio.setNivel(NivelJerarquia.SUPERVISOR);
        actor = new Usuario();
        actor.setId(1L);
        actor.setRol(duenio);
        actor.setCentro(centro);

        recepcion = new Rol();
        recepcion.setId(7L);
        recepcion.setNombre("Recepcion");
        recepcion.setNivel(NivelJerarquia.OPERATIVO);
        recepcion.setCentro(centro);
        when(rolRepository.findById(7L)).thenReturn(Optional.of(recepcion));
        when(usuarioRepository.save(any())).thenAnswer(inv -> {
            Usuario u = inv.getArgument(0);
            if (u.getId() == null) u.setId(50L);
            return u;
        });

        service = new UsuarioService(usuarioRepository, rolRepository, centroRepository, mock(SucursalRepository.class),
                encoder, mailService, tenantScope, mock(InstructorRepository.class), refreshTokenRepository, "prod",
                "https://app.gym.mx/");
    }

    private UsuarioRequest alta(String email) {
        return new UsuarioRequest(null, 7L, "Ana López", email, null, null);
    }

    @Test
    void elCorreoSeGuardaEnMinusculasYSinEspacios() {
        UsuarioService.UsuarioCreado creado = service.crear(actor, alta("  Ana.Lopez@Gym.MX "));
        assertEquals("ana.lopez@gym.mx", creado.usuario().email());
        verify(usuarioRepository).existsByEmail("ana.lopez@gym.mx");
    }

    @Test
    void altaConCorreoEnviadoLoIndica() {
        assertTrue(service.crear(actor, alta("ana@gym.mx")).accesoEnviado());
        verify(mailService).sendSyncHtml(any(), eq("ana@gym.mx"), contains("Gym Centro"), contains("Contraseña temporal"), contains("Entrar al sistema"));
    }

    @Test
    void siElCorreoNoSaleElUsuarioSeCreaYSeAvisa() {
        doThrow(new IllegalStateException("No hay una cuenta de correo configurada"))
                .when(mailService).sendSyncHtml(any(), anyString(), anyString(), anyString(), anyString());
        UsuarioService.UsuarioCreado creado = service.crear(actor, alta("ana@gym.mx"));
        assertFalse(creado.accesoEnviado());
        assertNotNull(creado.usuario());
        assertTrue(creado.usuario().mustChangePassword());
    }

    @Test
    void reenviarAccesoCambiaLaContrasenaYCierraSesiones() {
        Usuario nuevo = usuarioDelCentro(true);
        String hashAnterior = nuevo.getPasswordHash();
        service.reenviarAcceso(actor, 50L);
        assertNotEquals(hashAnterior, nuevo.getPasswordHash());
        verify(refreshTokenRepository).revokeAllForUser(50L);
        ArgumentCaptor<String> cuerpo = ArgumentCaptor.forClass(String.class);
        verify(mailService).sendSyncHtml(any(), eq("ana@gym.mx"), anyString(), cuerpo.capture(), anyString());
        assertTrue(nuevo.getPasswordHash().endsWith(cuerpo.getValue().replaceAll("(?s).*Contraseña temporal: (\\S+).*", "$1")));
        assertTrue(cuerpo.getValue().contains("https://app.gym.mx/login?email=ana%40gym.mx"), "el correo trae la liga de acceso");
    }

    @Test
    void reenviarAccesoSoloMientrasNoHayaActivadoSuCuenta() {
        usuarioDelCentro(false);
        assertThrows(IllegalStateException.class, () -> service.reenviarAcceso(actor, 50L));
        verifyNoInteractions(mailService);
    }

    @Test
    void reenviarAccesoSiElCorreoFallaAvisa() {
        usuarioDelCentro(true);
        doThrow(new IllegalStateException("SMTP caido")).when(mailService).sendSyncHtml(any(), anyString(), anyString(), anyString(), anyString());
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.reenviarAcceso(actor, 50L));
        assertTrue(e.getMessage().contains("SMTP caido"));
    }

    @Test
    void reenviarAccesoNoAplicaAUsuariosDeOtroCentro() {
        Usuario ajeno = usuarioDelCentro(true);
        Centro otro = new Centro();
        otro.setId(2L);
        ajeno.setCentro(otro);
        assertThrows(com.nexora.sport.exception.ResourceNotFoundException.class, () -> service.reenviarAcceso(actor, 50L));
        verifyNoInteractions(mailService);
    }

    private Usuario usuarioDelCentro(boolean mustChange) {
        Usuario u = new Usuario();
        u.setId(50L);
        u.setEmail("ana@gym.mx");
        u.setCentro(centro);
        u.setRol(recepcion);
        u.setPasswordHash("hash:viejo");
        u.setMustChangePassword(mustChange);
        when(usuarioRepository.findById(50L)).thenReturn(Optional.of(u));
        return u;
    }
}
