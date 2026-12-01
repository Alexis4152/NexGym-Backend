package com.nexora.sport.service;

import com.nexora.sport.dto.AsistenciaRequest;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import com.nexora.sport.security.TenantScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Registrar y anular asistencias. Las pruebas @Disabled describen el comportamiento esperado
 * de hallazgos de la revision 2026-11-30 (ver docs/revision-2026-11-30.md); se habilitan al corregir.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AsistenciaServiceTest {

    @Mock AsistenciaRepository asistenciaRepository;
    @Mock AlumnoRepository alumnoRepository;
    @Mock DisciplinaRepository disciplinaRepository;
    @Mock ClaseRepository claseRepository;
    @Mock CentroRepository centroRepository;
    @Mock MembresiaRepository membresiaRepository;
    @Mock TenantScope tenantScope;
    @Mock MembresiaService membresiaService;
    @Mock PagoMembresiaService pagoMembresiaService;
    @Mock AlcanceInstructorService alcanceInstructor;
    @Mock ReservaRepository reservaRepository;
    @Mock InscripcionClaseRepository inscripcionRepository;
    @Mock InscripcionClaseService inscripcionService;
    @Mock CupoClaseService cupoClase;
    @Mock BloqueoFilas bloqueoFilas;
    @Mock AusenciaHorarioFijoRepository ausenciaRepository;
    @Mock CalendarioCentroService calendario;
    @InjectMocks AsistenciaService service;

    private Centro centro;
    private Alumno alumno;
    private Membresia membresia;
    private Clase clase;
    private Usuario actor;

    @BeforeEach
    void setUp() {
        centro = new Centro();
        centro.setId(1L);
        centro.setPermitirAccesoConAdeudo(true);
        alumno = new Alumno();
        alumno.setId(10L);
        alumno.setNombre("Ana");
        alumno.setCentro(centro);
        membresia = new Membresia();
        membresia.setId(30L);
        membresia.setAlumno(alumno);
        membresia.setClasesRestantes(3);
        membresia.setPlanNombreSnapshot("10 clases");
        actor = new Usuario();
        actor.setId(1L);

        Disciplina box = new Disciplina();
        box.setId(4L);
        box.setNombre("Box");
        box.setActivo(true);
        box.setModalidad(ModalidadDisciplina.CLASES);
        Sucursal sucursal = new Sucursal();
        sucursal.setId(2L);
        sucursal.setNombre("Centro");
        clase = new Clase();
        clase.setId(20L);
        clase.setCentro(centro);
        clase.setSucursal(sucursal);
        clase.setDisciplina(box);
        clase.setActivo(true);
        clase.setDiaSemana(CupoClaseService.diaDe(LocalDate.now()));
        clase.setHoraInicio(LocalTime.of(0, 0));
        clase.setHoraFin(LocalTime.of(23, 59));
        clase.setCapacidadMaxima(10);

        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(tenantScope.sucursalesPermitidas(any())).thenReturn(null); // null = todas las sucursales
        when(centroRepository.findById(1L)).thenReturn(Optional.of(centro));
        when(alumnoRepository.findById(10L)).thenReturn(Optional.of(alumno));
        when(claseRepository.findById(20L)).thenReturn(Optional.of(clase));
        when(membresiaService.usablesHoy(alumno)).thenReturn(List.of(membresia));
        when(membresiaService.esUsableHoy(membresia)).thenReturn(true);
        when(membresiaService.cubreDisciplina(any(), any())).thenReturn(true);
        when(membresiaService.arrancarSiEsSuDia(any())).thenAnswer(inv -> inv.getArgument(0));
        when(membresiaRepository.findById(30L)).thenReturn(Optional.of(membresia));
        when(pagoMembresiaService.calcularSaldo(any())).thenReturn(BigDecimal.ZERO);
        // Tiene ese horario fijo: no hace falta apartar lugar.
        InscripcionClase fijo = new InscripcionClase();
        fijo.setId(40L);
        fijo.setFechaInicio(LocalDate.now().minusDays(7));
        when(inscripcionRepository.findFirstByAlumnoIdAndClaseIdAndActivaTrue(10L, 20L)).thenReturn(Optional.of(fijo));
        when(asistenciaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(bloqueoFilas.bloquear(eq(Membresia.class), eq(30L), anyString())).thenReturn(membresia);
    }

    private AsistenciaRequest pedido() {
        return new AsistenciaRequest(10L, null, 20L, 30L, null);
    }

    // ------------------------------------------------------------ comportamiento correcto hoy

    @Test
    void registraConSuHorarioFijo() {
        assertNotNull(service.registrar(actor, pedido()));
        verify(membresiaService).descontarClase(membresia);
    }

    @Test
    void alumnoDeOtroCentroNoSeEncuentra() {
        Centro otro = new Centro();
        otro.setId(2L);
        alumno.setCentro(otro);
        assertThrows(ResourceNotFoundException.class, () -> service.registrar(actor, pedido()));
        verify(asistenciaRepository, never()).save(any());
    }

    @Test
    void membresiaDeOtroAlumnoNoSeAcepta() {
        Alumno luis = new Alumno();
        luis.setId(99L);
        membresia.setAlumno(luis);
        assertThrows(ResourceNotFoundException.class, () -> service.registrar(actor, pedido()));
    }

    @Test
    void conAdeudoSeBloqueaSiElCentroNoLoPermite() {
        centro.setPermitirAccesoConAdeudo(false);
        when(pagoMembresiaService.calcularSaldo(any())).thenReturn(new BigDecimal("150.00"));
        assertThrows(IllegalStateException.class, () -> service.registrar(actor, pedido()));
        verify(membresiaService, never()).descontarClase(any());
    }

    @Test
    void claseQueNoEsHoySeRechaza() {
        clase.setDiaSemana(CupoClaseService.diaDe(LocalDate.now().plusDays(1)));
        assertThrows(IllegalStateException.class, () -> service.registrar(actor, pedido()));
    }

    @Test
    void anularDevuelveLaClaseALaMembresia() {
        Asistencia a = asistencia(LocalDate.now());
        when(asistenciaRepository.findById(80L)).thenReturn(Optional.of(a));
        service.anular(actor, 80L, " se registró dos veces ");
        assertEquals(4, membresia.getClasesRestantes());
        assertTrue(a.isAnulada());
        assertEquals("se registró dos veces", a.getAnuladaMotivo());
    }

    @Test
    void noSeAnulaUnaAsistenciaDeOtroDia() {
        when(asistenciaRepository.findById(81L)).thenReturn(Optional.of(asistencia(LocalDate.now().minusDays(1))));
        assertThrows(IllegalStateException.class, () -> service.anular(actor, 81L, "error"));
        assertEquals(3, membresia.getClasesRestantes());
    }

    @Test
    void noSeAnulaUnaAsistenciaDeOtroCentro() {
        Asistencia a = asistencia(LocalDate.now());
        Centro otro = new Centro();
        otro.setId(2L);
        a.setCentro(otro);
        when(asistenciaRepository.findById(82L)).thenReturn(Optional.of(a));
        assertThrows(ResourceNotFoundException.class, () -> service.anular(actor, 82L, "error"));
    }

    // ------------------------------------------------- hallazgos: comportamiento esperado

    @Test
    void claseDesactivadaSeRechaza() {
        clase.setActivo(false);
        assertThrows(RuntimeException.class, () -> service.registrar(actor, pedido()));
        verify(asistenciaRepository, never()).save(any());
    }

    @Test
    void claseDeUnaSucursalNoPermitidaSeRechaza() {
        when(tenantScope.sucursalesPermitidas(any())).thenReturn(Set.of(9L));
        when(tenantScope.sucursalPermite(any(), any())).thenAnswer(inv -> Long.valueOf(9L).equals(inv.getArgument(1)));
        assertThrows(RuntimeException.class, () -> service.registrar(actor, pedido()));
        verify(asistenciaRepository, never()).save(any());
    }

    @Test
    void instructorAcotadoNoRegistraEnClaseAjena() {
        Instructor yo = new Instructor();
        yo.setId(7L);
        when(alcanceInstructor.instructorAcotado(any())).thenReturn(Optional.of(yo));
        when(alcanceInstructor.esAlumnoDeSusClases(any(), any(), any())).thenReturn(true);
        when(alcanceInstructor.claseIds(yo)).thenReturn(Set.of(999L));
        assertThrows(RuntimeException.class, () -> service.registrar(actor, pedido()));
        verify(asistenciaRepository, never()).save(any());
    }

    private Asistencia asistencia(LocalDate fecha) {
        Asistencia a = new Asistencia();
        a.setCentro(centro);
        a.setAlumno(alumno);
        a.setMembresia(membresia);
        a.setFecha(fecha);
        return a;
    }
}
