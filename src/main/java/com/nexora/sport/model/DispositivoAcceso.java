package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Pantalla o tableta de la entrada de una sucursal (modo kiosco): el alumno escanea su QR y
 * el sistema le registra la asistencia y le muestra un mensaje.
 *
 * El dispositivo se vincula una sola vez con un codigo corto de un solo uso; despues se
 * identifica con un token largo del que solo se guarda el hash (SHA-256). El token solo sirve
 * para escanear: no da acceso a nada mas del sistema. Revocar = activo false.
 */
@Entity
@Table(name = "dispositivos_acceso")
@Getter
@Setter
public class DispositivoAcceso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id", nullable = false)
    private Sucursal sucursal;

    @Column(nullable = false, length = 80)
    private String nombre;

    /** Enlace propio de la pantalla: https://sistema/{enlace} (p. ej. "plaza"). Unico en todo el sistema. */
    @Column(unique = true, length = 40)
    private String enlace;

    /** Que controla: hoy solo la pantalla; TORNIQUETE queda listo para cuando se integre uno. */
    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_control", nullable = false, length = 20)
    private TipoControlAcceso tipoControl = TipoControlAcceso.PANTALLA;

    /** Lector de QR fisico o camara del equipo (lo configura el centro). */
    @Enumerated(EnumType.STRING)
    @Column(name = "modo_lectura", nullable = false, columnDefinition = "varchar(10) not null default 'LECTOR'")
    private ModoLectura modoLectura = ModoLectura.LECTOR;

    @Column(name = "token_hash", unique = true, length = 64)
    private String tokenHash;

    @Column(name = "codigo_vinculacion", unique = true, length = 12)
    private String codigoVinculacion;

    @Column(name = "codigo_expira_en")
    private LocalDateTime codigoExpiraEn;

    @Column(name = "vinculado_en")
    private LocalDateTime vinculadoEn;

    @Column(name = "ultimo_uso")
    private LocalDateTime ultimoUso;

    @Column(nullable = false)
    private boolean activo = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creado_por")
    private Usuario creadoPor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
