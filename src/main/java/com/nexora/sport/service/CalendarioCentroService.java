package com.nexora.sport.service;

import com.nexora.sport.dto.DiaInhabilDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Centro;
import com.nexora.sport.model.DiaInhabil;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DiaInhabilRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

/**
 * Dias habiles de un centro: los que abre segun Centro#operaDomingos (lunes a sabado o lunes
 * a domingo), menos los dias inhabiles que registre el dueno (festivos, cierres). Se usa para
 * el "siguiente dia habil" en que arranca una membresia, y para no contar faltas ni mandar
 * recordatorios de horario fijo en un dia que el centro no abre.
 */
@Service
public class CalendarioCentroService {

    /** Tope de busqueda del siguiente dia habil (por si el dueno registro un cierre muy largo). */
    private static final int MAX_DIAS_BUSQUEDA = 366;

    private final DiaInhabilRepository diaInhabilRepository;
    private final CentroRepository centroRepository;

    public CalendarioCentroService(DiaInhabilRepository diaInhabilRepository, CentroRepository centroRepository) {
        this.diaInhabilRepository = diaInhabilRepository;
        this.centroRepository = centroRepository;
    }

    @Transactional(readOnly = true)
    public boolean esDiaHabil(Centro centro, LocalDate fecha) {
        if (!centro.isOperaDomingos() && fecha.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
        return !diaInhabilRepository.existsByCentroIdAndFecha(centro.getId(), fecha);
    }

    @Transactional(readOnly = true)
    public boolean esDiaHabil(Long centroId, LocalDate fecha) {
        return esDiaHabil(centroRepository.findById(centroId).orElseThrow(), fecha);
    }

    /** El primer dia habil DESPUES de `desde`. */
    @Transactional(readOnly = true)
    public LocalDate siguienteDiaHabil(Long centroId, LocalDate desde) {
        Centro centro = centroRepository.findById(centroId).orElseThrow();
        LocalDate d = desde.plusDays(1);
        for (int i = 0; i < MAX_DIAS_BUSQUEDA && !esDiaHabil(centro, d); i++) d = d.plusDays(1);
        return d;
    }

    @Transactional(readOnly = true)
    public List<DiaInhabilDto> listar(Long centroId) {
        // Los pasados ya no sirven para nada operativo: se muestran solo de un mes atras en adelante.
        return diaInhabilRepository.findByCentroIdAndFechaGreaterThanEqualOrderByFechaAsc(centroId, LocalDate.now().minusMonths(1))
                .stream().map(d -> new DiaInhabilDto(d.getId(), d.getFecha(), d.getDescripcion())).toList();
    }

    @Transactional
    public DiaInhabilDto agregar(Long centroId, DiaInhabilDto request) {
        if (diaInhabilRepository.existsByCentroIdAndFecha(centroId, request.fecha())) {
            throw new IllegalStateException("El " + request.fecha() + " ya está registrado como día inhábil");
        }
        DiaInhabil d = new DiaInhabil();
        d.setCentro(centroRepository.getReferenceById(centroId));
        d.setFecha(request.fecha());
        d.setDescripcion(request.descripcion() != null && !request.descripcion().isBlank() ? request.descripcion().trim() : null);
        d = diaInhabilRepository.save(d);
        return new DiaInhabilDto(d.getId(), d.getFecha(), d.getDescripcion());
    }

    @Transactional
    public void eliminar(Long centroId, Long id) {
        DiaInhabil d = diaInhabilRepository.findById(id)
                .filter(x -> x.getCentro().getId().equals(centroId))
                .orElseThrow(() -> new ResourceNotFoundException("Día inhábil no encontrado"));
        diaInhabilRepository.delete(d);
    }
}
