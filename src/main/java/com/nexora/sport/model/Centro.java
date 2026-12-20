package com.nexora.sport.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;

/** Un centro deportivo / gimnasio: la frontera de tenant de todo el sistema. */
@Entity
@Table(name = "centros")
@Getter
@Setter
public class Centro {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String nombre;

    @Column(name = "slug_publico", unique = true, length = 80)
    private String slugPublico;

    @Column(name = "catalogo_publico_activo", nullable = false)
    private boolean catalogoPublicoActivo = false;

    @Column(name = "color_primario", length = 9)
    private String colorPrimario = "#1c6690";

    @Column(name = "logo_url", length = 300)
    private String logoUrl;

    @Column(length = 30)
    private String telefono;

    @Column(name = "email_contacto", length = 150)
    private String emailContacto;

    /** Texto compuesto a partir de `domicilio` (lo leen tickets, tienda en linea, etc.). */
    @Column(length = 250)
    private String direccion;

    @Embedded
    private Domicilio domicilio;

    @Column(nullable = false)
    private boolean activo = true;

    /** Maximo de sucursales activas que puede tener el centro (plan contratado). Solo lo
     * asigna el SUPER_ADMIN; null = sin limite. Se valida al crear una sucursal. */
    @Column(name = "limite_sucursales")
    private Integer limiteSucursales;

    @Column(name = "apartados_activo", nullable = false)
    private boolean apartadosActivo = false;

    @Column(name = "horas_apartado_default", nullable = false)
    private int horasApartadoDefault = 24;

    @Column(name = "monto_maximo_descuento_apartado", precision = 10, scale = 2)
    private BigDecimal montoMaximoDescuentoApartado;

    @Column(name = "porcentaje_maximo_descuento_apartado", precision = 5, scale = 2)
    private BigDecimal porcentajeMaximoDescuentoApartado;

    /**
     * Politica global del centro: si un alumno con saldo pendiente puede seguir
     * accediendo (check-in). Vive aqui (no en Plan/Membresia) porque es una decision
     * operativa del gimnasio, igual que apartadosActivo. El futuro modulo de
     * Asistencia es quien debera leerla; por ahora solo se deja disponible.
     */
    @Column(name = "permitir_acceso_con_adeudo", nullable = false)
    private boolean permitirAccesoConAdeudo = true;

    /**
     * Dias de operacion: false = lunes a sabado (el domingo no es dia habil), true = lunes a
     * domingo. Junto con los dias inhabiles registrados (ver DiaInhabil) define el "siguiente
     * dia habil" en que arranca una membresia (ver CalendarioCentroService). No cambia la
     * duracion de la membresia: esa se cuenta en dias calendario.
     */
    @Column(name = "opera_domingos", nullable = false, columnDefinition = "boolean not null default false")
    private boolean operaDomingos = false;

    /** Dias sin asistir para que una membresia activa aparezca en el reporte de riesgo de abandono. */
    @Column(name = "dias_inactividad_riesgo", nullable = false)
    private int diasInactividadRiesgo = 14;

    // ---- Notificaciones proactivas (seccion 18 del encargo: config sencilla por centro) ----

    /** Vencimientos/pagos/renovaciones/avisos administrativos de membresia. */
    @Column(name = "notificaciones_membresia_activo", nullable = false)
    private boolean notificacionesMembresiaActivo = true;

    /** Reservas, recordatorios y cambios/cancelaciones de clase. */
    @Column(name = "notificaciones_clase_activo", nullable = false)
    private boolean notificacionesClaseActivo = true;

    /** Stock bajo/agotado/recuperado y productos nuevos. columnDefinition con DEFAULT:
     * a diferencia de los demas flags de notificaciones (que nacieron con la tabla),
     * este se agrega a un Centro que ya puede tener filas -- sin el DEFAULT a nivel SQL,
     * el ALTER TABLE ... NOT NULL fallaria contra filas existentes. */
    @Column(name = "notificaciones_inventario_activo", nullable = false, columnDefinition = "boolean not null default true")
    private boolean notificacionesInventarioActivo = true;

    @Column(name = "notificaciones_email_activo", nullable = false)
    private boolean notificacionesEmailActivo = true;

    /** Si esta apagado, las notificaciones se siguen generando (historial/auditoria) pero no aparecen en la campana. */
    @Column(name = "notificaciones_interno_activo", nullable = false)
    private boolean notificacionesInternoActivo = true;

    /** CSV de dias-antes para avisar vencimiento de membresia, p.ej. "7,3,1,0" (0 = el mismo dia). */
    @Column(name = "notificaciones_dias_antes_vencimiento", length = 60)
    private String notificacionesDiasAntesVencimiento = "7,3,1,0";

    /** Horas de anticipacion para el recordatorio de clase reservada. Null o 0 = desactivado. */
    @Column(name = "notificaciones_horas_antes_clase")
    private Integer notificacionesHorasAntesClase = 24;

    /** Hora del dia en que se cierran automaticamente los cortes de caja que alguien olvido
     * cerrar (seccion 34 del encargo, mismo mecanismo que CashCut en DemoPV -- ahi es una
     * config global unica; aqui vive por Centro porque cada gimnasio opera en su propio
     * horario). Null = desactivado, nadie se cierra solo. Ver CorteCajaAutoCloseJob. */
    @Column(name = "hora_cierre_automatico_corte")
    private LocalTime horaCierreAutomaticoCorte;

    /** Cuando corrio por ultima vez el cierre automatico del centro: asi no se repite si el
     * servidor se reinicia, y si se perdio la hora se pone al dia dentro de la ventana (ver
     * HorarioCierreCaja). Tambien se marca al cambiar la hora, para que el siguiente cierre sea
     * la proxima vez que llegue la hora nueva y no en ese momento. */
    @Column(name = "ultimo_cierre_automatico_en")
    private java.time.LocalDateTime ultimoCierreAutomaticoEn;

    /** Conteo ciego (homologado con DemoPV#Tienda.blindCashCount): mientras el corte esta
     * abierto, el cajero no ve su efectivo esperado; lo ve hasta despues de cerrar con su
     * conteo. Dueno/Administrador siempre lo ven. Apagado por default. */
    @Column(name = "conteo_ciego", nullable = false, columnDefinition = "boolean default false")
    private boolean conteoCiego = false;

    /** El reporte de fin de dia de las cajas le llega al dueño del centro por default; puede
     * apagarlo (ver DestinatariosReporteCajaService). */
    @Column(name = "reporte_caja_al_dueno", nullable = false, columnDefinition = "boolean default true")
    private boolean reporteCajaAlDueno = true;

    /** Modulo de creditos (fiado): el POS puede vender a credito a un alumno y en Ventas y
     * tienda aparece "Creditos" para cobrar. Apagado por default; cada centro decide. */
    @Column(name = "creditos_activo", nullable = false, columnDefinition = "boolean default false")
    private boolean creditosActivo = false;

    /** Deuda maxima por alumno; null = sin limite. */
    @Column(name = "credito_limite_alumno", precision = 12, scale = 2)
    private java.math.BigDecimal creditoLimiteAlumno;

    /** Anticipo de apartados de membresia con tarjeta. Solo lo prende el SUPER_ADMIN: todavia no hay banco conectado. */
    @Column(name = "apartados_pago_tarjeta", nullable = false, columnDefinition = "boolean default false")
    private boolean apartadosPagoTarjeta = false;

    /** Anticipo de apartados de membresia por transferencia, a la cuenta que captura el Dueño. */
    @Column(name = "transferencia_activa", nullable = false, columnDefinition = "boolean default false")
    private boolean transferenciaActiva = false;

    @Column(name = "transferencia_banco", length = 80)
    private String transferenciaBanco;

    @Column(name = "transferencia_titular", length = 150)
    private String transferenciaTitular;

    @Column(name = "transferencia_clabe", length = 18)
    private String transferenciaClabe;

    @Column(name = "transferencia_cuenta", length = 30)
    private String transferenciaCuenta;

    @Column(name = "transferencia_instrucciones", length = 300)
    private String transferenciaInstrucciones;

    /** Interes (%) que se suma a cada compra a credito; null = no se cobra. */
    @Column(name = "credito_interes_venta", precision = 5, scale = 2)
    private java.math.BigDecimal creditoInteresVenta;

    /** Interes (%) por deuda sin pagar, cada creditoInteresDeudaDias dias; null = no se cobra. */
    @Column(name = "credito_interes_deuda", precision = 5, scale = 2)
    private java.math.BigDecimal creditoInteresDeuda;

    @Column(name = "credito_interes_deuda_dias")
    private Integer creditoInteresDeudaDias;

    /** Desde cuando aplica la regla actual: nunca se cobra interes de antes. */
    @Column(name = "credito_interes_deuda_desde")
    private LocalDateTime creditoInteresDeudaDesde;

    // ---- Credito a plazo (regimen aparte del limite/intereses; conviven) ----

    /** Toggle del regimen de credito a plazo: membresias con plazo de meses + mora semanal, y
     *  productos a liquidar cada viernes. Apagado = solo el fiado clasico (limite/intereses). */
    @Column(name = "credito_plazos_activo", nullable = false, columnDefinition = "boolean default false")
    private boolean creditoPlazosActivo = false;

    /** Mora que se suma por cada semana vencida de una membresia a credito (default $50). */
    @Column(name = "credito_mora_semanal", precision = 10, scale = 2, columnDefinition = "numeric(10,2) default 50")
    private BigDecimal creditoMoraSemanal = new BigDecimal("50.00");

    /** Meses de plazo de una membresia a credito antes de que empiece la mora semanal (default 1). */
    @Column(name = "credito_membresia_plazo_meses", columnDefinition = "integer default 1")
    private Integer creditoMembresiaPlazoMeses = 1;

    /** Tope de meses: al pasarlo, se bloquea otorgarle credito (membresia y producto) (default 2). */
    @Column(name = "credito_membresia_plazo_max_meses", columnDefinition = "integer default 2")
    private Integer creditoMembresiaPlazoMaxMeses = 2;

    /** Dia de la semana que es el ultimo para pagar los productos a credito a plazo (default viernes).
     *  Ese dia solo se otorga credito de producto si se liquida ese mismo dia; pasado sin pagar, se
     *  bloquea dar mas credito de productos hasta liquidar (no cobra mora en dinero). */
    @Enumerated(EnumType.STRING)
    @Column(name = "credito_producto_dia_pago", length = 10, columnDefinition = "varchar(10) default 'FRIDAY'")
    private DayOfWeek creditoProductoDiaPago = DayOfWeek.FRIDAY;

    /** Atajo "todos": si true, todos los planes/articulos vendibles son elegibles a credito a plazo
     *  y la lista explicita se ignora. Si false y la lista esta vacia = ninguno. */
    @Column(name = "credito_plazos_todos_planes", nullable = false, columnDefinition = "boolean default false")
    private boolean creditoPlazosTodosPlanes = false;

    @Column(name = "credito_plazos_todos_articulos", nullable = false, columnDefinition = "boolean default false")
    private boolean creditoPlazosTodosArticulos = false;

    /** Planes de membresia elegibles para credito a plazo (si no esta el atajo "todos"). */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "centro_credito_planes",
            joinColumns = @JoinColumn(name = "centro_id"),
            inverseJoinColumns = @JoinColumn(name = "plan_id"))
    private Set<MembresiaPlan> creditoPlanes = new HashSet<>();

    /** Articulos (productos vendibles) elegibles para credito a plazo (si no esta el atajo "todos"). */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "centro_credito_articulos",
            joinColumns = @JoinColumn(name = "centro_id"),
            inverseJoinColumns = @JoinColumn(name = "articulo_id"))
    private Set<ArticuloInventario> creditoArticulos = new HashSet<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** Si este centro aplica el regimen de credito a plazo a ese plan. */
    public boolean planElegibleCredito(MembresiaPlan plan) {
        if (!creditoPlazosActivo || plan == null) return false;
        if (creditoPlazosTodosPlanes) return true;
        return creditoPlanes.stream().anyMatch(p -> p.getId().equals(plan.getId()));
    }

    /** Dia limite de pago de los productos a credito, con viernes por defecto si no esta configurado. */
    public DayOfWeek diaPagoProductoCredito() {
        return creditoProductoDiaPago != null ? creditoProductoDiaPago : DayOfWeek.FRIDAY;
    }

    /** Si este centro aplica el regimen de credito a plazo a ese articulo. */
    public boolean articuloElegibleCredito(ArticuloInventario articulo) {
        if (!creditoPlazosActivo || articulo == null) return false;
        if (creditoPlazosTodosArticulos) return true;
        return creditoArticulos.stream().anyMatch(a -> a.getId().equals(articulo.getId()));
    }
}
