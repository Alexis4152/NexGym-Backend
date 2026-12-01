package com.nexora.sport.service;

import com.nexora.sport.dto.RolRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.RolRepository;
import com.nexora.sport.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Nadie se otorga (ni otorga) mas de lo que tiene: escalada de privilegios via roles. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RolServiceTest {

    @Mock RolRepository rolRepository;
    @Mock UsuarioRepository usuarioRepository;
    @InjectMocks RolService service;

    private Centro centro;
    private Usuario admin;

    @BeforeEach
    void setUp() {
        centro = new Centro();
        centro.setId(1L);
        Rol rolAdmin = new Rol();
        rolAdmin.setNivel(NivelJerarquia.ADMIN);
        rolAdmin.setSecciones(Set.of(Seccion.ALUMNOS, Seccion.ROLES));
        rolAdmin.setPermisos(Set.of());
        admin = new Usuario();
        admin.setId(5L);
        admin.setRol(rolAdmin);
        admin.setCentro(centro);
        when(rolRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void adminNoPuedeOtorgarUnPermisoQueElNoTiene() {
        Rol recepcion = rol(20L, centro, NivelJerarquia.OPERATIVO);
        when(rolRepository.findById(20L)).thenReturn(Optional.of(recepcion));
        RolRequest req = new RolRequest("Recepcion", Set.of("ALUMNOS"), "OPERATIVO", Set.of("ALUMNOS_EDITAR"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.actualizar(admin, 1L, 20L, req));
        assertTrue(e.getMessage().contains("ALUMNOS_EDITAR"));
        verify(rolRepository, never()).save(any());
    }

    @Test
    void adminNoPuedeModificarUnRolDeSuMismoNivel() {
        Rol otroAdmin = rol(21L, centro, NivelJerarquia.ADMIN);
        when(rolRepository.findById(21L)).thenReturn(Optional.of(otroAdmin));
        RolRequest req = new RolRequest("Gerente", Set.of("ALUMNOS"), "ADMIN", Set.of());
        assertThrows(IllegalStateException.class, () -> service.actualizar(admin, 1L, 21L, req));
    }

    @Test
    void adminNoPuedeSubirUnRolASuNivel() {
        Rol recepcion = rol(20L, centro, NivelJerarquia.OPERATIVO);
        when(rolRepository.findById(20L)).thenReturn(Optional.of(recepcion));
        RolRequest req = new RolRequest("Recepcion", Set.of("ALUMNOS"), "ADMIN", Set.of());
        assertThrows(IllegalStateException.class, () -> service.actualizar(admin, 1L, 20L, req));
    }

    @Test
    void rolDeOtroCentroNoSeEncuentra() {
        Centro otro = new Centro();
        otro.setId(2L);
        when(rolRepository.findById(30L)).thenReturn(Optional.of(rol(30L, otro, NivelJerarquia.OPERATIVO)));
        RolRequest req = new RolRequest("X", Set.of("ALUMNOS"), "OPERATIVO", Set.of());
        assertThrows(ResourceNotFoundException.class, () -> service.actualizar(admin, 1L, 30L, req));
    }

    @Test
    void soloLaPlataformaCreaRoles() {
        RolRequest req = new RolRequest("Nuevo", Set.of("ALUMNOS"), "OPERATIVO", Set.of());
        assertThrows(IllegalStateException.class, () -> service.crear(admin, 1L, centro, req));
    }

    @Test
    void niLaPlataformaCreaUnRolDeNivelSupervisorDesdeLaApi() {
        Rol rolSa = new Rol();
        rolSa.setNivel(NivelJerarquia.SUPER_ADMIN);
        Usuario sa = new Usuario();
        sa.setRol(rolSa);
        RolRequest req = new RolRequest("Socio", Set.of("ALUMNOS"), "SUPERVISOR", Set.of());
        assertThrows(IllegalStateException.class, () -> service.crear(sa, 1L, centro, req));
    }

    private static Rol rol(Long id, Centro centro, NivelJerarquia nivel) {
        Rol r = new Rol();
        r.setId(id);
        r.setCentro(centro);
        r.setNombre("Rol " + id);
        r.setNivel(nivel);
        r.setSecciones(new java.util.HashSet<>(Set.of(Seccion.ALUMNOS)));
        r.setPermisos(new java.util.HashSet<>());
        return r;
    }
}
