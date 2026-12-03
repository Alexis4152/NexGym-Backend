package com.nexora.sport.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ajustes de datos/esquema que deben correr UNA sola vez por base (ddl-auto=update no los
 * hace y en Coolify no hay forma comoda de correr psql en cada deploy). Cada uno se anota en
 * migraciones_aplicadas para no repetirse: p. ej. si el dueno vuelve a darle al Entrenador un
 * permiso que aqui se le quito, el siguiente arranque no se lo vuelve a quitar.
 */
@Component
@Order(2)
public class MigracionesUnaVez implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(MigracionesUnaVez.class);

    private final JdbcTemplate jdbc;

    public MigracionesUnaVez(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        try {
            jdbc.execute("create table if not exists migraciones_aplicadas (" +
                    "clave varchar(100) primary key, aplicada_en timestamp not null default now())");
        } catch (Exception e) {
            log.error("No se pudo crear migraciones_aplicadas: {}", e.getMessage());
            return;
        }

        // Un diploma por instructor sin importar sus disciplinas: la columna deja de ser obligatoria.
        aplicar("2026-10-documento-instructor-sin-disciplina",
                "alter table documentos_instructor alter column disciplina_id drop not null");

        // El Entrenador ya no registra asistencias por defecto: el dueno se lo da en Roles si quiere.
        aplicar("2026-10-entrenador-sin-registrar-asistencias",
                "delete from role_permisos where permiso = 'ASISTENCIAS_REGISTRAR' " +
                "and role_id in (select id from roles where es_sistema = true and nombre = 'Entrenador')");

        // Quien ya usaba el sistema antes de la pantalla de Terminos/Aviso de privacidad no debe
        // toparsela de la nada: se dan por aceptados. Solo se le pide a quien se dé de alta después.
        aplicar("2026-10-terminos-usuarios-existentes",
                "update usuarios set " +
                "terminos_aceptados_en = coalesce(terminos_aceptados_en, created_at, now()), " +
                "aviso_privacidad_aceptado_en = coalesce(aviso_privacidad_aceptado_en, created_at, now())");

        // Hibernate creo un CHECK con la lista de permisos de ese momento y ddl-auto=update nunca lo
        // actualiza: cada permiso nuevo (p. ej. los de descuentos) se rechazaria al guardarlo.
        // El enum ya lo valida la aplicacion.
        aplicar("2026-10-permisos-sin-check",
                "alter table role_permisos drop constraint if exists role_permisos_permiso_check; " +
                "alter table usuario_permisos_extra drop constraint if exists usuario_permisos_extra_permiso_check; " +
                "alter table usuario_permisos_revocados drop constraint if exists usuario_permisos_revocados_permiso_check");

        // Los permisos de descuentos los tiene siempre el Dueño (y la plataforma); a nadie mas por defecto.
        aplicar("2026-10-descuentos-al-dueno",
                "insert into role_permisos (role_id, permiso) " +
                "select r.id, p.permiso from roles r cross join (values ('DESCUENTOS_CONFIGURAR'), ('DESCUENTOS_APLICAR')) p(permiso) " +
                "where r.nivel in ('SUPERVISOR', 'SUPER_ADMIN') " +
                "and not exists (select 1 from role_permisos rp where rp.role_id = r.id and rp.permiso = p.permiso)");

        // Articulos que ya ofrecian descuento publico de apartado: ese % pasa a ser su tope, para que
        // la oferta siga valida (ahora debe caber en el tope del articulo).
        aplicar("2026-10-tope-desde-descuento-apartado",
                "update articulos_inventario set descuento_maximo_porcentaje = descuento_apartado_porcentaje " +
                "where descuento_apartado_porcentaje > 0 and descuento_maximo_porcentaje is null and descuento_maximo_monto is null");

        // Una asistencia por alumno, clase y dia (o por acceso libre a una disciplina y dia): un
        // doble escaneo simultaneo no descuenta dos clases. AsistenciaService lo valida antes con
        // mensaje claro; esto solo cubre la carrera entre dos peticiones al mismo tiempo.
        aplicar("2026-11-asistencia-unica-por-dia",
                "create unique index if not exists ux_asistencias_alumno_clase_fecha " +
                "on asistencias (alumno_id, clase_id, fecha) where clase_id is not null; " +
                "create unique index if not exists ux_asistencias_alumno_libre_fecha " +
                "on asistencias (alumno_id, disciplina_id, fecha) where clase_id is null and disciplina_id is not null");

        // Una asistencia anulada ya no cuenta: se puede volver a registrar la buena ese mismo dia.
        aplicar("2026-11-asistencia-unica-sin-anuladas",
                "drop index if exists ux_asistencias_alumno_clase_fecha; " +
                "drop index if exists ux_asistencias_alumno_libre_fecha; " +
                "create unique index ux_asistencias_alumno_clase_fecha " +
                "on asistencias (alumno_id, clase_id, fecha) where clase_id is not null and anulada = false; " +
                "create unique index ux_asistencias_alumno_libre_fecha " +
                "on asistencias (alumno_id, disciplina_id, fecha) where clase_id is null and disciplina_id is not null and anulada = false");

        // Un solo horario fijo activo por alumno y clase (dos altas simultaneas no lo duplican).
        aplicar("2026-11-inscripcion-clase-unica",
                "create unique index if not exists ux_inscripciones_clase_activa " +
                "on inscripciones_clase (alumno_id, clase_id) where activa = true");

        // Enlace personal "Mis clases" (Alumno#tokenMisClases) para los alumnos que ya existian.
        aplicar("2026-11-token-mis-clases",
                "update alumnos set token_mis_clases = gen_random_uuid()::text where token_mis_clases is null");

        permisosCreditos();

        // Interes de creditos (tipo nuevo, sin usuario cuando lo carga el sistema) y venta a credito
        // sin pago: no necesita corte de caja.
        aplicar("2026-12-creditos-interes-y-sin-corte",
                "alter table creditos_movimientos drop constraint if exists creditos_movimientos_tipo_check; " +
                "alter table creditos_movimientos alter column registrado_por drop not null; " +
                "alter table ventas alter column corte_caja_id drop not null");
        aplicar("2026-12-creditos-autorizar-al-dueno",
                "insert into role_permisos (role_id, permiso) " +
                "select r.id, 'CREDITOS_AUTORIZAR' from roles r where r.nivel in ('SUPERVISOR', 'SUPER_ADMIN') " +
                "and not exists (select 1 from role_permisos rp where rp.role_id = r.id and rp.permiso = 'CREDITOS_AUTORIZAR')");

        // Instalaciones que ya tenian direccion propia la conservan; las demas usan la de su sucursal.
        // Pantallas de acceso que ya existian: un enlace propio para cada una (se puede cambiar).
        aplicar("2026-12-enlace-pantallas",
                "update dispositivos_acceso set enlace = 'acceso-' || id where enlace is null and activo = true");

        // Telefono unico por alumno: AlumnoService lo valida con mensaje claro; esto cubre dos altas a la vez.
        // Los alumnos de antes quedan con clave null (puede haber repetidos) hasta que cambien su numero.
        aplicar("2026-12-alumno-telefono-unico",
                "create unique index if not exists ux_alumnos_telefono on alumnos (centro_id, telefono_clave) " +
                "where telefono_clave is not null and deleted_at is null");

        aplicar("2026-11-lugares-direccion-sucursal",
                "update lugares set usa_direccion_sucursal = false where direccion is not null and trim(direccion) <> ''");
    }

    private void permisosCreditos() {
        // Dueños y encargados: todo el modulo. Quien ya puede vender: tambien dar credito (el
        // modulo solo funciona si el centro lo activa en su configuracion).
        aplicar("2026-11-permisos-creditos",
                "insert into role_permisos (role_id, permiso) " +
                "select r.id, p.permiso from roles r cross join (values ('CREDITOS_VER'), ('CREDITOS_OTORGAR'), ('CREDITOS_COBRAR')) as p(permiso) " +
                "where r.nivel in ('SUPERVISOR', 'ADMIN') " +
                "and not exists (select 1 from role_permisos rp where rp.role_id = r.id and rp.permiso = p.permiso); " +
                "insert into role_permisos (role_id, permiso) " +
                "select distinct rp.role_id, 'CREDITOS_OTORGAR' from role_permisos rp where rp.permiso = 'VENTAS_CREAR' " +
                "and not exists (select 1 from role_permisos x where x.role_id = rp.role_id and x.permiso = 'CREDITOS_OTORGAR')");
    }

    private void aplicar(String clave, String sql) {
        try {
            Integer ya = jdbc.queryForObject("select count(*) from migraciones_aplicadas where clave = ?", Integer.class, clave);
            if (ya != null && ya > 0) return;
            jdbc.execute(sql);
            jdbc.update("insert into migraciones_aplicadas (clave) values (?)", clave);
            log.info("Migracion aplicada: {}", clave);
        } catch (Exception e) {
            // Nunca impedir el arranque por esto; se reintenta en el siguiente.
            log.error("No se pudo aplicar la migracion {}: {}", clave, e.getMessage());
        }
    }
}
