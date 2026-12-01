package com.nexora.sport.repository;

import com.nexora.sport.model.DispositivoAcceso;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DispositivoAccesoRepository extends JpaRepository<DispositivoAcceso, Long> {
    List<DispositivoAcceso> findByCentroIdOrderByNombre(Long centroId);
    Optional<DispositivoAcceso> findByTokenHashAndActivoTrue(String tokenHash);
    Optional<DispositivoAcceso> findByCodigoVinculacionAndActivoTrue(String codigo);

    Optional<DispositivoAcceso> findByEnlace(String enlace);

    Optional<DispositivoAcceso> findByEnlaceAndActivoTrue(String enlace);
}
