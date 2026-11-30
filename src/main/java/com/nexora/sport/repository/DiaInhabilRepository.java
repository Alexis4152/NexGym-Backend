package com.nexora.sport.repository;

import com.nexora.sport.model.DiaInhabil;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface DiaInhabilRepository extends JpaRepository<DiaInhabil, Long> {

    boolean existsByCentroIdAndFecha(Long centroId, LocalDate fecha);

    List<DiaInhabil> findByCentroIdAndFechaGreaterThanEqualOrderByFechaAsc(Long centroId, LocalDate desde);
}
