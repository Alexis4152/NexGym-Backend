package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * Producto/configuracion que ofrece el gimnasio (catalogo). NO confundir con
 * {@link Membresia}, que es la instancia contratada por un alumno y conserva su propio
 * snapshot historico independiente de los cambios posteriores a este plan.
 */
@Entity
@Table(name = "membresia_planes")
@Getter
@Setter
public class MembresiaPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "centro_id", nullable = false)
    private Centro centro;

    @Column(nullable = false, length = 100)
    private String nombre;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_plan", nullable = false, length = 20)
    private TipoPlanMembresia tipoPlan;

    /** Obligatorio cuando tipoPlan=PERIODO; opcional (vigencia extra) cuando POR_CLASES. */
    @Column(name = "duracion_cantidad")
    private Integer duracionCantidad;

    @Enumerated(EnumType.STRING)
    @Column(name = "duracion_unidad", length = 10)
    private UnidadDuracion duracionUnidad;

    /** Obligatorio cuando tipoPlan=POR_CLASES/PASE (PASE siempre queda fijo en 1). */
    @Column(name = "numero_clases_incluidas")
    private Integer numeroClasesIncluidas;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    /** Todas las disciplinas del centro, sin restriccion ni limite de cantidad. */
    @Column(name = "acceso_completo", nullable = false)
    private boolean accesoCompleto = false;

    /**
     * Cuantas disciplinas de {@link #disciplinas} puede elegir el alumno al contratar
     * (1 = una sola; >1 = "combo", ej. Combate Plus = 2 de 4). Sin efecto si
     * accesoCompleto=true o si disciplinas esta vacio.
     */
    @Column(name = "max_disciplinas_seleccionables")
    private Integer maxDisciplinasSeleccionables = 1;

    @Column(name = "permite_abonos", nullable = false)
    private boolean permiteAbonos = false;

    /** Pago minimo del primer abono cuando permiteAbonos=true (opcional). */
    @Column(name = "monto_minimo_abono", precision = 10, scale = 2)
    private BigDecimal montoMinimoAbono;

    /** Tope informativo de alumnos simultaneos con este plan (no se valida aun en asignacion). */
    @Column(name = "limite_alumnos")
    private Integer limiteAlumnos;

    /** Topes de descuento que fija el Dueño (ver TopeDescuento): monto y % del precio. Opcionales
     * e independientes; si los dos estan vacios, a este plan no se le puede descontar. */
    @Column(name = "descuento_maximo_monto", precision = 10, scale = 2)
    private BigDecimal descuentoMaximoMonto;

    @Column(name = "descuento_maximo_porcentaje", precision = 5, scale = 2)
    private BigDecimal descuentoMaximoPorcentaje;

    /**
     * Price lock: al contratar este plan, la membresia conserva su precio durante
     * {@link #congelacionMeses} meses; las renovaciones del mismo plan cobran ese precio aunque
     * el plan suba de precio despues (ver MembresiaService#construirMembresia).
     */
    @Column(name = "precio_congelable", nullable = false, columnDefinition = "boolean default false")
    private boolean precioCongelable = false;

    /** Meses que dura el precio congelado desde el alta (default 12). Solo aplica si precioCongelable. */
    @Column(name = "congelacion_meses")
    private Integer congelacionMeses = 12;

    /** Ventana de promocion: el plan solo se puede contratar (altas nuevas) dentro de este rango.
     *  Null = siempre disponible. Las renovaciones de un alumno ya congelado se respetan aunque pase. */
    @Column(name = "disponible_desde")
    private LocalDate disponibleDesde;

    @Column(name = "disponible_hasta")
    private LocalDate disponibleHasta;

    @Column(nullable = false)
    private boolean activo = true;

    /** Imagen opcional del plan (POS, catalogo publico), servida por /uploads. */
    @Column(name = "imagen_url", length = 300)
    private String imagenUrl;

    /** Como da acceso este plan (antes vivia en la disciplina como modalidad). Null = AMBAS (compat.). */
    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_acceso", length = 20)
    private TipoAccesoPlan tipoAcceso = TipoAccesoPlan.AMBAS;

    /** Horario del acceso libre de este plan: 24 horas, o de apertura a cierre. Solo aplica si da acceso libre. */
    @Column(name = "acceso_libre_24h", nullable = false, columnDefinition = "boolean default true")
    private boolean accesoLibre24h = true;

    /** Si cierre es antes que apertura, el horario cruza la medianoche (p. ej. 18:00 a 02:00). */
    @Column(name = "acceso_libre_apertura")
    private java.time.LocalTime accesoLibreApertura;

    @Column(name = "acceso_libre_cierre")
    private java.time.LocalTime accesoLibreCierre;

    /** Null se trata como AMBAS para no romper planes creados antes del tipo de acceso. */
    public boolean daAccesoLibre() {
        return tipoAcceso == null || tipoAcceso != TipoAccesoPlan.POR_CLASES;
    }

    public boolean daClases() {
        return tipoAcceso == null || tipoAcceso != TipoAccesoPlan.ACCESO_LIBRE;
    }

    /** Si a esa hora se permite el acceso libre con este plan. */
    public boolean accesoLibreAbiertoA(java.time.LocalTime hora) {
        if (accesoLibre24h || accesoLibreApertura == null || accesoLibreCierre == null) return true;
        if (accesoLibreCierre.isAfter(accesoLibreApertura)) {
            return !hora.isBefore(accesoLibreApertura) && hora.isBefore(accesoLibreCierre);
        }
        return !hora.isBefore(accesoLibreApertura) || hora.isBefore(accesoLibreCierre); // cruza la medianoche
    }

    /** "24 horas" o "06:00 a 22:00". */
    public String horarioAccesoLibre() {
        if (accesoLibre24h || accesoLibreApertura == null || accesoLibreCierre == null) return "24 horas";
        return accesoLibreApertura + " a " + accesoLibreCierre;
    }

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "membresia_plan_disciplinas",
            joinColumns = @JoinColumn(name = "plan_id"),
            inverseJoinColumns = @JoinColumn(name = "disciplina_id")
    )
    private Set<Disciplina> disciplinas = new HashSet<>();
}
