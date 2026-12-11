package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "alumnos")
@Getter
@Setter
public class Alumno {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    /** Sucursal donde esta inscrito (alcance de un Admin restringido a una sucursal). Null = visible centro-wide. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sucursal_id")
    private Sucursal sucursal;

    @Column(nullable = false, length = 150)
    private String nombre;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    @Column(length = 30)
    private String telefono;

    /** Ultimos 10 digitos del telefono; indice unico por centro (ver MigracionesUnaVez). Null = menor de edad, sin telefono,
     * o alumno de antes de la regla que no se ha vuelto a guardar. */
    @Column(name = "telefono_clave", length = 10)
    private String telefonoClave;

    /** Menor de edad: "telefono" es el de su padre o tutor (ver ReglaTelefonoAlumno). */
    @Column(name = "menor_de_edad", nullable = false, columnDefinition = "boolean default false")
    private boolean menorDeEdad = false;

    @Column(name = "tutor_nombre", length = 150)
    private String tutorNombre;

    /** Fecha de nacimiento del padre o tutor (menor de edad). Se captura para validar su
     * identificacion oficial (INE) al habilitar credito (ver CreditoService#autorizar). */
    @Column(name = "tutor_fecha_nacimiento")
    private LocalDate tutorFechaNacimiento;

    /** Menor que usa el mismo telefono que otro alumno de su familia. */
    @Column(name = "telefono_compartido", nullable = false, columnDefinition = "boolean default false")
    private boolean telefonoCompartido = false;

    @Column(length = 150)
    private String email;

    @Column(name = "contacto_emergencia_nombre", length = 150)
    private String contactoEmergenciaNombre;

    @Column(name = "contacto_emergencia_telefono", length = 30)
    private String contactoEmergenciaTelefono;

    @Column(name = "foto_url", length = 300)
    private String fotoUrl;

    /** Token opaco unico (UUID) para el QR personal del alumno: lo genera
     * AlumnoService#crear y lo escanea un lector fisico (mismo mecanismo que un
     * codigo de barras) en Asistencia/POS/formularios de busqueda para identificarlo
     * sin escribir su nombre. Globalmente unico (no solo por centro), asi que su
     * busqueda no necesita acotarse por centro antes de validar pertenencia. */
    @Column(name = "codigo_qr", unique = true, length = 40)
    private String codigoQr;

    /** Token opaco (UUID) del enlace personal "Mis clases" (/mis-clases/{token}): sin cuenta ni
     * contrasena, el alumno ve ahi sus horarios fijos y reservas y avisa que no ira (libera su
     * lugar). Distinto del QR a proposito: el QR registra asistencia y se ensena en recepcion;
     * este se manda por correo/WhatsApp. Se puede regenerar si se comparte por error. */
    @Column(name = "token_mis_clases", unique = true, length = 40)
    private String tokenMisClases;

    @Column(length = 1000)
    private String observaciones;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoAlumno estado = EstadoAlumno.ACTIVO;

    @Column(name = "fecha_ingreso", nullable = false)
    private LocalDate fechaIngreso = LocalDate.now();

    /** El dueño (o quien tenga CREDITOS_AUTORIZAR) decide a quien se le puede vender a credito. */
    @Column(name = "credito_autorizado", nullable = false, columnDefinition = "boolean default false")
    private boolean creditoAutorizado = false;

    @Column(name = "credito_autorizado_por")
    private Long creditoAutorizadoPor;

    @Column(name = "credito_autorizado_en")
    private LocalDateTime creditoAutorizadoEn;

    /**
     * Bloqueo del regimen de credito a plazo (Centro#creditoPlazosActivo): se enciende solo
     * cuando una membresia a credito llega al tope de meses sin liquidar. Mientras este en true
     * no se le otorga credito (ni membresia ni producto) y en POS/check-in sale el aviso de pasar
     * a administracion. Solo lo apaga el dueño (CreditoService#desbloquearPlazos): "pagar y pasar
     * a administracion". Independiente de creditoAutorizado.
     */
    @Column(name = "credito_bloqueado_plazos", nullable = false, columnDefinition = "boolean default false")
    private boolean creditoBloqueadoPlazos = false;

    @Column(name = "credito_bloqueado_plazos_en")
    private LocalDateTime creditoBloqueadoPlazosEn;

    @Column(name = "credito_bloqueado_plazos_motivo", length = 300)
    private String creditoBloqueadoPlazosMotivo;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    /**
     * Momento de la baja mas reciente (estado paso a INACTIVO/SUSPENDIDO). NO se limpia
     * al reactivarse (se conserva como historial), igual que Membresia#suspendidaMotivo.
     * Es el unico evento realmente timestamped para el reporte de "bajas por periodo".
     */
    @Column(name = "fecha_baja")
    private LocalDateTime fechaBaja;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "alumno_disciplinas",
            joinColumns = @JoinColumn(name = "alumno_id"),
            inverseJoinColumns = @JoinColumn(name = "disciplina_id")
    )
    private Set<Disciplina> disciplinas = new HashSet<>();
}
