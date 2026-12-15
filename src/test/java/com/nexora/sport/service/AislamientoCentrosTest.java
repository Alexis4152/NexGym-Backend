package com.nexora.sport.service;

import com.nexora.sport.dto.ClaseRequest;
import com.nexora.sport.dto.ReservaRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Hallazgo C1 de la revision 2026-11-30: operaciones que reciben un id y no validan que el
 * registro sea del centro de quien la hace. Cada prueba describe el comportamiento ESPERADO
 * (rechazar sin tocar nada).
 * El actor es del centro 1; el registro, del centro 2.
 */
class AislamientoCentrosTest {

    private TenantScope tenantScope;
    private Centro centroAjeno;
    private Usuario actor;

    @BeforeEach
    void setUp() {
        tenantScope = mock(TenantScope.class, Mockito.withSettings().strictness(org.mockito.quality.Strictness.LENIENT));
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(tenantScope.sucursalPermite(any(), any())).thenReturn(true);
        centroAjeno = new Centro();
        centroAjeno.setId(2L);
        Rol rol = new Rol();
        rol.setNivel(NivelJerarquia.SUPERVISOR);
        actor = new Usuario();
        actor.setId(1L);
        actor.setRol(rol);
    }

    @Test
    void noSeMarcaRealizadaLaCompraDeOtroCentro() {
        CompraRepository compraRepository = mock(CompraRepository.class);
        BloqueoFilas bloqueo = mock(BloqueoFilas.class);
        Compra ajena = new Compra();
        ajena.setId(5L);
        ajena.setCentro(centroAjeno);
        Proveedor proveedor = new Proveedor();
        proveedor.setId(3L);
        proveedor.setNombre("Proveedor ajeno");
        ajena.setProveedor(proveedor);
        when(bloqueo.bloquear(eq(Compra.class), eq(5L), anyString())).thenReturn(ajena);
        when(compraRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        CompraService service = new CompraService(compraRepository, mock(CompraItemRepository.class),
                mock(ProveedorRepository.class),
                mock(ArticuloInventarioRepository.class), mock(SucursalRepository.class),
                mock(MovimientoInventarioRepository.class), mock(CategoriaMovimientoRepository.class),
                mock(MovimientoFinancieroRepository.class), mock(CorteCajaRepository.class),
                mock(CajaRegistradoraRepository.class), mock(MovimientoEfectivoService.class),
                mock(CentroRepository.class), tenantScope, bloqueo);

        assertThrows(ResourceNotFoundException.class, () -> service.marcarRealizada(5L, actor));
        assertEquals(EstadoCompra.PLANEADA, ajena.getEstado());
    }

    @Test
    void noSeReservaEnLaClaseDeOtroCentro() {
        ReservaRepository reservaRepository = mock(ReservaRepository.class);
        ClaseRepository claseRepository = mock(ClaseRepository.class);
        AlumnoRepository alumnoRepository = mock(AlumnoRepository.class);
        Clase clase = claseDe(centroAjeno);
        Alumno alumno = new Alumno();
        alumno.setId(9L);
        alumno.setNombre("Ajeno");
        alumno.setCentro(centroAjeno);
        when(claseRepository.findById(20L)).thenReturn(Optional.of(clase));
        when(alumnoRepository.findById(9L)).thenReturn(Optional.of(alumno));
        when(reservaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        ReservaService service = new ReservaService(reservaRepository, claseRepository, alumnoRepository,
                mock(CentroRepository.class), tenantScope, mock(NotificacionService.class),
                mock(AlcanceInstructorService.class), mock(CupoClaseService.class), mock(InscripcionClaseRepository.class));

        assertThrows(ResourceNotFoundException.class,
                () -> service.crear(actor, new ReservaRequest(20L, 9L, proximaFecha(clase))));
        verify(reservaRepository, never()).save(any());
    }

    @Test
    void noSeEditaLaClaseDeOtroCentro() {
        ClaseRepository claseRepository = mock(ClaseRepository.class);
        SucursalRepository sucursalRepository = mock(SucursalRepository.class);
        DisciplinaRepository disciplinaRepository = mock(DisciplinaRepository.class);
        Clase ajena = claseDe(centroAjeno);
        when(claseRepository.findById(20L)).thenReturn(Optional.of(ajena));
        when(claseRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sucursalRepository.findById(1L)).thenReturn(Optional.of(ajena.getSucursal()));
        when(disciplinaRepository.findById(4L)).thenReturn(Optional.of(ajena.getDisciplina()));
        ClaseService service = new ClaseService(claseRepository, disciplinaRepository, mock(InstructorRepository.class),
                mock(LugarRepository.class), sucursalRepository, mock(CentroRepository.class), mock(ReservaRepository.class),
                tenantScope, mock(NotificacionService.class), mock(AlcanceInstructorService.class),
                mock(CupoClaseService.class), mock(InscripcionClaseRepository.class));

        ClaseRequest req = new ClaseRequest(1L, 4L, null, ajena.getDiaSemana().name(),
                LocalTime.of(9, 0), LocalTime.of(10, 0), null, 1);
        assertThrows(ResourceNotFoundException.class, () -> service.actualizar(actor, 20L, req));
        verify(claseRepository, never()).save(any());
    }

    @Test
    void noSeReservaEnUnaFechaQueNoEsElDiaDeLaClase() {
        ReservaRepository reservaRepository = mock(ReservaRepository.class);
        ClaseRepository claseRepository = mock(ClaseRepository.class);
        AlumnoRepository alumnoRepository = mock(AlumnoRepository.class);
        Centro propio = new Centro();
        propio.setId(1L);
        Clase clase = claseDe(propio);
        Alumno alumno = new Alumno();
        alumno.setId(9L);
        alumno.setNombre("Ana");
        alumno.setCentro(propio);
        when(claseRepository.findById(20L)).thenReturn(Optional.of(clase));
        when(alumnoRepository.findById(9L)).thenReturn(Optional.of(alumno));
        when(reservaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        ReservaService service = new ReservaService(reservaRepository, claseRepository, alumnoRepository,
                mock(CentroRepository.class), tenantScope, mock(NotificacionService.class),
                mock(AlcanceInstructorService.class), mock(CupoClaseService.class), mock(InscripcionClaseRepository.class));

        LocalDate otroDia = proximaFecha(clase).plusDays(1);
        assertThrows(IllegalStateException.class, () -> service.crear(actor, new ReservaRequest(20L, 9L, otroDia)));
        verify(reservaRepository, never()).save(any());
    }

    private static Clase claseDe(Centro centro) {
        Sucursal s = new Sucursal();
        s.setId(1L);
        s.setNombre("Sucursal");
        s.setCentro(centro);
        Disciplina d = new Disciplina();
        d.setId(4L);
        d.setNombre("Box");
        d.setCentro(centro);
        d.setRequiereInstalacion(false);
        Clase c = new Clase();
        c.setId(20L);
        c.setCentro(centro);
        c.setSucursal(s);
        c.setDisciplina(d);
        c.setDiaSemana(DiaSemana.LUNES);
        c.setHoraInicio(LocalTime.of(9, 0));
        c.setHoraFin(LocalTime.of(10, 0));
        c.setCapacidadMaxima(10);
        return c;
    }

    private static LocalDate proximaFecha(Clase c) {
        return CupoClaseService.proximaOcurrencia(c.getDiaSemana()).plusWeeks(1);
    }
}
