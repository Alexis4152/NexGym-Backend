package com.nexora.sport.repository;

import com.nexora.sport.model.PagoFaltante;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PagoFaltanteRepository extends JpaRepository<PagoFaltante, Long> {
    List<PagoFaltante> findByFaltanteIdOrderByCreatedAtAsc(Long faltanteId);
}
