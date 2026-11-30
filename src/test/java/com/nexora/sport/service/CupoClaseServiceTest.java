package com.nexora.sport.service;

import com.nexora.sport.model.Clase;
import com.nexora.sport.model.DiaSemana;
import com.nexora.sport.model.EstadoReserva;
import com.nexora.sport.repository.InscripcionClaseRepository;
import com.nexora.sport.repository.ReservaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Cupo de una clase = horarios fijos vigentes + reservas no canceladas. */
@ExtendWith(MockitoExtension.class)
class CupoClaseServiceTest {

    @Mock InscripcionClaseRepository inscripcionRepository;
    @Mock ReservaRepository reservaRepository;
    @InjectMocks CupoClaseService cupo;

    private Clase clase(int capacidad) {
        Clase c = new Clase();
        c.setId(7L);
        c.setCapacidadMaxima(capacidad);
        return c;
    }

    @Test
    void ocupadosSumaHorariosFijosYReservas() {
        LocalDate f = LocalDate.of(2026, 11, 11);
        when(inscripcionRepository.countOcupando(7L, f)).thenReturn(3L);
        when(reservaRepository.countByClaseIdAndFechaAndEstadoNot(7L, f, EstadoReserva.CANCELADA)).thenReturn(2L);
        assertEquals(5, cupo.ocupados(clase(10), f));
        assertEquals(5, cupo.disponibles(clase(10), f));
    }

    @Test
    void disponiblesNuncaEsNegativo() {
        LocalDate f = LocalDate.of(2026, 11, 11);
        when(inscripcionRepository.countOcupando(7L, f)).thenReturn(4L);
        when(reservaRepository.countByClaseIdAndFechaAndEstadoNot(7L, f, EstadoReserva.CANCELADA)).thenReturn(3L);
        assertEquals(0, cupo.disponibles(clase(5), f));
    }

    @Test
    void proximaOcurrenciaIncluyeHoyYNuncaPasaDeUnaSemana() {
        LocalDate hoy = LocalDate.now();
        for (DiaSemana d : DiaSemana.values()) {
            LocalDate p = CupoClaseService.proximaOcurrencia(d);
            assertFalse(p.isBefore(hoy), d + " no debe caer en el pasado");
            assertTrue(p.isBefore(hoy.plusDays(7)), d + " debe caer dentro de los proximos 7 dias");
            assertEquals(d, CupoClaseService.diaDe(p));
        }
        assertEquals(hoy, CupoClaseService.proximaOcurrencia(CupoClaseService.diaDe(hoy)));
    }

    @Test
    void diaDeMapeaElEnumEnElOrdenCorrecto() {
        LocalDate lunes = LocalDate.of(2026, 11, 9);
        assertEquals(DayOfWeek.MONDAY, lunes.getDayOfWeek());
        assertEquals(DiaSemana.LUNES, CupoClaseService.diaDe(lunes));
        assertEquals(DiaSemana.DOMINGO, CupoClaseService.diaDe(lunes.plusDays(6)));
    }
}
