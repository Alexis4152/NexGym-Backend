package com.nexora.sport.service;

import com.nexora.sport.model.*;
import com.nexora.sport.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Falta = tenia su lugar apartado, no aviso y no paso lista. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FaltasHorarioFijoJobTest {

    private static final LocalDate MARTES = LocalDate.of(2026, 11, 10);

    @Mock CentroRepository centroRepository;
    @Mock ClaseRepository claseRepository;
    @Mock InscripcionClaseRepository inscripcionRepository;
    @Mock AusenciaHorarioFijoRepository ausenciaRepository;
    @Mock AsistenciaRepository asistenciaRepository;
    @Mock CalendarioCentroService calendario;
    @InjectMocks FaltasHorarioFijoJob job;

    private Centro centro;
    private Clase clase;
    private InscripcionClase inscripcion;

    @BeforeEach
    void setUp() {
        centro = new Centro();
        centro.setId(1L);
        clase = new Clase();
        clase.setId(10L);
        clase.setDiaSemana(DiaSemana.MARTES);
        clase.setHoraInicio(LocalTime.of(7, 0));
        clase.setHoraFin(LocalTime.of(8, 0));
        Alumno alumno = new Alumno();
        alumno.setId(5L);
        inscripcion = new InscripcionClase();
        inscripcion.setId(3L);
        inscripcion.setAlumno(alumno);
        inscripcion.setClase(clase);
        inscripcion.setCreatedAt(LocalDateTime.of(2026, 11, 1, 10, 0));

        when(calendario.esDiaHabil(centro, MARTES)).thenReturn(true);
        when(claseRepository.findByCentroIdAndActivoTrue(1L)).thenReturn(List.of(clase));
        when(inscripcionRepository.findOcupando(10L, MARTES)).thenReturn(List.of(inscripcion));
        when(ausenciaRepository.existsByInscripcionIdAndFecha(3L, MARTES)).thenReturn(false);
        when(asistenciaRepository.findByAlumnoIdAndFecha(5L, MARTES)).thenReturn(List.of());
    }

    @Test
    void registraFaltaSiNoVinoNiAviso() {
        assertEquals(1, job.registrarFaltas(centro, MARTES));
        ArgumentCaptor<AusenciaHorarioFijo> captor = ArgumentCaptor.forClass(AusenciaHorarioFijo.class);
        verify(ausenciaRepository).save(captor.capture());
        assertEquals(TipoAusenciaHorario.FALTA, captor.getValue().getTipo());
        assertEquals(MARTES, captor.getValue().getFecha());
    }

    @Test
    void noHayFaltaSiPasoListaEnEsaClase() {
        Asistencia a = new Asistencia();
        a.setClase(clase);
        when(asistenciaRepository.findByAlumnoIdAndFecha(5L, MARTES)).thenReturn(List.of(a));
        assertEquals(0, job.registrarFaltas(centro, MARTES));
        verify(ausenciaRepository, never()).save(any());
    }

    @Test
    void noDuplicaNiPisaUnAviso() {
        when(ausenciaRepository.existsByInscripcionIdAndFecha(3L, MARTES)).thenReturn(true);
        assertEquals(0, job.registrarFaltas(centro, MARTES));
    }

    @Test
    void noCuentaSiSeInscribioDespuesDeLaClase() {
        inscripcion.setCreatedAt(LocalDateTime.of(MARTES, LocalTime.of(9, 0)));
        assertEquals(0, job.registrarFaltas(centro, MARTES));
    }

    @Test
    void enDiaInhabilNoHayFaltas() {
        when(calendario.esDiaHabil(centro, MARTES)).thenReturn(false);
        assertEquals(0, job.registrarFaltas(centro, MARTES));
        verifyNoInteractions(inscripcionRepository);
    }
}
