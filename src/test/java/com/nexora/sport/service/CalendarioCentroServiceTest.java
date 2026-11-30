package com.nexora.sport.service;

import com.nexora.sport.dto.DiaInhabilDto;
import com.nexora.sport.model.Centro;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DiaInhabilRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Dias habiles: lunes-sabado o lunes-domingo, menos los dias inhabiles registrados. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CalendarioCentroServiceTest {

    // Semana de referencia: lunes 9 a domingo 15 de noviembre de 2026.
    private static final LocalDate MIERCOLES = LocalDate.of(2026, 11, 11);
    private static final LocalDate JUEVES = LocalDate.of(2026, 11, 12);
    private static final LocalDate SABADO = LocalDate.of(2026, 11, 14);
    private static final LocalDate DOMINGO = LocalDate.of(2026, 11, 15);
    private static final LocalDate LUNES = LocalDate.of(2026, 11, 16);

    @Mock DiaInhabilRepository diaInhabilRepository;
    @Mock CentroRepository centroRepository;
    @InjectMocks CalendarioCentroService calendario;

    private final Centro centro = new Centro();

    @BeforeEach
    void setUp() {
        centro.setId(1L);
        when(centroRepository.findById(1L)).thenReturn(Optional.of(centro));
        when(diaInhabilRepository.existsByCentroIdAndFecha(anyLong(), any())).thenReturn(false);
    }

    @Test
    void lunesASabadoElDomingoNoEsHabil() {
        centro.setOperaDomingos(false);
        assertTrue(calendario.esDiaHabil(centro, SABADO));
        assertFalse(calendario.esDiaHabil(centro, DOMINGO));
        assertEquals(LUNES, calendario.siguienteDiaHabil(1L, SABADO));
    }

    @Test
    void lunesADomingoElDomingoSiEsHabil() {
        centro.setOperaDomingos(true);
        assertTrue(calendario.esDiaHabil(centro, DOMINGO));
        assertEquals(DOMINGO, calendario.siguienteDiaHabil(1L, SABADO));
    }

    @Test
    void saltaLosDiasInhabilesRegistrados() {
        centro.setOperaDomingos(false);
        when(diaInhabilRepository.existsByCentroIdAndFecha(eq(1L), eq(JUEVES))).thenReturn(true);
        when(diaInhabilRepository.existsByCentroIdAndFecha(eq(1L), eq(JUEVES.plusDays(1)))).thenReturn(true);
        when(diaInhabilRepository.existsByCentroIdAndFecha(eq(1L), eq(SABADO))).thenReturn(true);
        assertFalse(calendario.esDiaHabil(centro, JUEVES));
        // jueves, viernes y sabado inhabiles + domingo no opera => lunes
        assertEquals(LUNES, calendario.siguienteDiaHabil(1L, MIERCOLES));
    }

    @Test
    void noPermiteRegistrarDosVecesElMismoDia() {
        when(diaInhabilRepository.existsByCentroIdAndFecha(1L, JUEVES)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> calendario.agregar(1L, new DiaInhabilDto(null, JUEVES, "Festivo")));
    }
}
