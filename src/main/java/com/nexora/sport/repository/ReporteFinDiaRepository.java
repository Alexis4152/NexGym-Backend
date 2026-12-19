package com.nexora.sport.repository;

import com.nexora.sport.model.EstadoReporteFinDia;
import com.nexora.sport.model.ReporteFinDia;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReporteFinDiaRepository extends JpaRepository<ReporteFinDia, Long> {
    List<ReporteFinDia> findByEstadoOrderByIdAsc(EstadoReporteFinDia estado);
}
