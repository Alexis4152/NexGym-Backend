package com.nexora.sport.service;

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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Avisar que no ira a su horario fijo: solo fechas validas de la clase. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AvisoAusenciaTest {

    @Mock InscripcionClaseRepository inscripcionRepository;
    @Mock ClaseRepository claseRepository;
    @Mock AlumnoRepository alumnoRepository;
    @Mock MembresiaRepository membresiaRepository;
    @Mock ReservaRepository reservaRepository;
    @Mock CentroRepository centroRepository;
    @Mock TenantScope tenantScope;
    @Mock MembresiaService membresiaService;
    @Mock CupoClaseService cupoClase;
    @Mock BloqueoFilas bloqueoFilas;
    @Mock AlcanceInstructorService alcanceInstructor;
    @Mock AusenciaHorarioFijoRepository ausenciaRepository;
    @Mock CalendarioCentroService calendario;
    @InjectMocks InscripcionClaseService service;

    private InscripcionClase inscripcion;
    private LocalDate proxima;

    @BeforeEach
    void setUp() {
        Disciplina box = new Disciplina();
        box.setNombre("Box");
        Clase clase = new Clase();
        clase.setId(10L);
        clase.setDisciplina(box);
        // Clase de MANANA para que hoy siempre sea "antes de que empiece".
        LocalDate manana = LocalDate.now().plusDays(1);
        clase.setDiaSemana(CupoClaseService.diaDe(manana));
        clase.setHoraInicio(LocalTime.of(7, 0));
        clase.setHoraFin(LocalTime.of(8, 0));
        Centro centro = new Centro();
        centro.setId(1L);
        inscripcion = new InscripcionClase();
        inscripcion.setId(3L);
        inscripcion.setClase(clase);
        inscripcion.setCentro(centro);
        proxima = manana;
        when(calendario.esDiaHabil(any(Centro.class), any())).thenReturn(true);
        when(ausenciaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void avisoValidoQuedaRegistradoComoAviso() {
        AusenciaHorarioFijo x = service.registrarAviso(inscripcion, proxima, "  viaje ", null);
        assertEquals(TipoAusenciaHorario.AVISO, x.getTipo());
        assertEquals("viaje", x.getMotivo());
    }

    @Test
    void noSePuedeAvisarDeUnDiaQueNoEsDeLaClase() {
        assertThrows(IllegalStateException.class, () -> service.registrarAviso(inscripcion, proxima.plusDays(1), null, null));
    }

    @Test
    void noSePuedeAvisarDelPasado() {
        assertThrows(IllegalStateException.class, () -> service.registrarAviso(inscripcion, proxima.minusWeeks(1), null, null));
    }

    @Test
    void noHaceFaltaAvisarSiElCentroNoAbre() {
        when(calendario.esDiaHabil(any(Centro.class), any())).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> service.registrarAviso(inscripcion, proxima, null, null));
    }

    @Test
    void noDuplicaAvisos() {
        when(ausenciaRepository.existsByInscripcionIdAndFecha(3L, proxima)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> service.registrarAviso(inscripcion, proxima, null, null));
    }

    @Test
    void quitarAvisoFallaSiSuLugarYaSeOcupo() {
        AusenciaHorarioFijo aviso = new AusenciaHorarioFijo();
        aviso.setInscripcion(inscripcion);
        aviso.setFecha(proxima);
        aviso.setTipo(TipoAusenciaHorario.AVISO);
        when(cupoClase.disponibles(inscripcion.getClase(), proxima)).thenReturn(0L);
        assertThrows(IllegalStateException.class, () -> service.quitarAvisoValidado(aviso));
        verify(ausenciaRepository, never()).delete(any());
    }
}
