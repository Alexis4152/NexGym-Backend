package com.nexora.sport.service;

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

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Enlace publico "Mis clases": el token es la unica credencial, nada fuera de ese alumno. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MisClasesServiceTest {

    private static final String TOKEN = "11111111-2222-3333-4444-555555555555";

    @Mock AlumnoRepository alumnoRepository;
    @Mock InscripcionClaseRepository inscripcionRepository;
    @Mock AusenciaHorarioFijoRepository ausenciaRepository;
    @Mock ReservaRepository reservaRepository;
    @Mock InscripcionClaseService inscripcionService;
    @Mock ReservaService reservaService;
    @Mock CalendarioCentroService calendario;
    @Mock TenantScope tenantScope;
    @Mock EnlaceMisClases enlace;
    @InjectMocks MisClasesService service;

    private Centro centro;
    private Alumno ana;
    private Alumno otro;

    @BeforeEach
    void setUp() {
        centro = new Centro();
        centro.setId(1L);
        centro.setActivo(true);
        ana = alumno(10L, "Ana Sofía López");
        otro = alumno(11L, "Luis Pérez");
        when(alumnoRepository.findByTokenMisClasesAndDeletedAtIsNull(TOKEN)).thenReturn(Optional.of(ana));
    }

    @Test
    void tokenInexistenteNoDaAcceso() {
        assertThrows(ResourceNotFoundException.class, () -> service.ver("no-existe"));
    }

    @Test
    void centroDesactivadoInvalidaElEnlace() {
        centro.setActivo(false);
        assertThrows(ResourceNotFoundException.class, () -> service.ver(TOKEN));
    }

    @Test
    void soloMuestraElPrimerNombre() {
        assertEquals("Ana", service.ver(TOKEN).alumnoNombre());
    }

    @Test
    void noPuedeAvisarAusenciaEnElHorarioDeOtroAlumno() {
        InscripcionClase ajena = new InscripcionClase();
        ajena.setId(50L);
        ajena.setAlumno(otro);
        ajena.setActiva(true);
        when(inscripcionRepository.findById(50L)).thenReturn(Optional.of(ajena));
        assertThrows(ResourceNotFoundException.class,
                () -> service.avisar(TOKEN, 50L, LocalDate.now().plusDays(7), null));
        verify(inscripcionService, never()).registrarAviso(any(), any(), any(), any());
    }

    @Test
    void noPuedeQuitarElAvisoDeOtroAlumno() {
        InscripcionClase ajena = new InscripcionClase();
        ajena.setAlumno(otro);
        AusenciaHorarioFijo aviso = new AusenciaHorarioFijo();
        aviso.setInscripcion(ajena);
        when(ausenciaRepository.findById(60L)).thenReturn(Optional.of(aviso));
        assertThrows(ResourceNotFoundException.class, () -> service.quitarAviso(TOKEN, 60L));
        verify(inscripcionService, never()).quitarAvisoValidado(any());
    }

    @Test
    void noPuedeCancelarLaReservaDeOtroAlumno() {
        when(reservaRepository.findById(70L)).thenReturn(Optional.of(reserva(otro, LocalDate.now().plusDays(1), EstadoReserva.RESERVADA)));
        assertThrows(ResourceNotFoundException.class, () -> service.cancelarReserva(TOKEN, 70L));
        verify(reservaService, never()).cancelarPorAlumno(any());
    }

    @Test
    void noPuedeCancelarUnaReservaYaCancelada() {
        when(reservaRepository.findById(71L)).thenReturn(Optional.of(reserva(ana, LocalDate.now().plusDays(1), EstadoReserva.CANCELADA)));
        assertThrows(IllegalStateException.class, () -> service.cancelarReserva(TOKEN, 71L));
    }

    @Test
    void cancelaSuPropiaReservaFutura() {
        Reserva r = reserva(ana, LocalDate.now().plusDays(1), EstadoReserva.RESERVADA);
        when(reservaRepository.findById(72L)).thenReturn(Optional.of(r));
        service.cancelarReserva(TOKEN, 72L);
        verify(reservaService).cancelarPorAlumno(r);
    }

    @Test
    void regenerarInvalidaElTokenAnterior() {
        ana.setTokenMisClases(TOKEN);
        when(tenantScope.scopeId(any())).thenReturn(1L);
        when(alumnoRepository.findById(10L)).thenReturn(Optional.of(ana));
        service.regenerar(new Usuario(), 10L);
        assertNotEquals(TOKEN, ana.getTokenMisClases());
        assertEquals(36, ana.getTokenMisClases().length());
    }

    @Test
    void recepcionDeOtroCentroNoObtieneElEnlace() {
        when(tenantScope.scopeId(any())).thenReturn(2L);
        when(alumnoRepository.findById(10L)).thenReturn(Optional.of(ana));
        assertThrows(ResourceNotFoundException.class, () -> service.enlaceDe(new Usuario(), 10L));
    }

    private Alumno alumno(Long id, String nombre) {
        Alumno a = new Alumno();
        a.setId(id);
        a.setNombre(nombre);
        a.setCentro(centro);
        return a;
    }

    private static Reserva reserva(Alumno alumno, LocalDate fecha, EstadoReserva estado) {
        Clase c = new Clase();
        c.setHoraInicio(LocalTime.of(7, 0));
        Reserva r = new Reserva();
        r.setAlumno(alumno);
        r.setClase(c);
        r.setFecha(fecha);
        r.setEstado(estado);
        return r;
    }
}
