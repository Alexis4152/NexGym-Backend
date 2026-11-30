package com.nexora.sport.service;

import com.nexora.sport.model.Clase;
import com.nexora.sport.model.DiaSemana;
import com.nexora.sport.model.EstadoReserva;
import com.nexora.sport.repository.InscripcionClaseRepository;
import com.nexora.sport.repository.ReservaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Cupo de una ocurrencia (clase + fecha). Ocupan lugar los horarios fijos vigentes (ver
 * InscripcionClaseRepository#countOcupando) mas las reservas de esa fecha que no esten
 * canceladas. Un alumno con horario fijo nunca tiene ademas reserva para esa clase (ver
 * ReservaService#crear y AsistenciaService#registrar), asi que no se cuenta dos veces.
 */
@Service
public class CupoClaseService {

    private final InscripcionClaseRepository inscripcionRepository;
    private final ReservaRepository reservaRepository;

    public CupoClaseService(InscripcionClaseRepository inscripcionRepository, ReservaRepository reservaRepository) {
        this.inscripcionRepository = inscripcionRepository;
        this.reservaRepository = reservaRepository;
    }

    @Transactional(readOnly = true)
    public long ocupados(Clase clase, LocalDate fecha) {
        return inscripcionRepository.countOcupando(clase.getId(), fecha)
                + reservaRepository.countByClaseIdAndFechaAndEstadoNot(clase.getId(), fecha, EstadoReserva.CANCELADA);
    }

    @Transactional(readOnly = true)
    public long disponibles(Clase clase, LocalDate fecha) {
        return Math.max(0, clase.getCapacidadMaxima() - ocupados(clase, fecha));
    }

    /** Siguiente fecha (hoy incluido) en que cae ese dia de la semana. */
    public static LocalDate proximaOcurrencia(DiaSemana dia) {
        LocalDate hoy = LocalDate.now();
        int diff = (dia.ordinal() + 1 - hoy.getDayOfWeek().getValue() + 7) % 7;
        return hoy.plusDays(diff);
    }

    public static DiaSemana diaDe(LocalDate fecha) {
        return DiaSemana.values()[fecha.getDayOfWeek().getValue() - 1];
    }
}
