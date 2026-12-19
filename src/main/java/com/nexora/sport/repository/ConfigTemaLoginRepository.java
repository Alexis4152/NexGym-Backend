package com.nexora.sport.repository;

import com.nexora.sport.model.ConfigTemaLogin;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ConfigTemaLoginRepository extends JpaRepository<ConfigTemaLogin, Long> {
    /** La fila unica (la mas antigua, por si alguna vez se duplicara). */
    Optional<ConfigTemaLogin> findFirstByOrderByIdAsc();
}
