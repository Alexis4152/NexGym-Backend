package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Ajuste global del inicio de sesion (homologado con DemoPV#LoginThemeConfig): si se muestra el
 * tema de temporada del mes (Reyes, Dia de las Madres, Navidad... ver loginThemes.js en el front)
 * o el pase de acceso sin adornos. Es de plataforma -- el Login es el mismo para todos los
 * centros --, asi que solo un SUPER_ADMIN lo cambia (TemaLoginService).
 *
 * Solo debe existir una fila; con la tabla vacia cuenta como activado y la fila se crea la
 * primera vez que alguien lo cambia.
 */
@Entity
@Table(name = "config_tema_login")
@Getter
@Setter
public class ConfigTemaLogin {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "temporada_activa", nullable = false)
    private boolean temporadaActiva = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actualizado_por")
    private Usuario actualizadoPor;
}
