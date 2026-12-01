package com.nexora.sport.config;

import com.nexora.sport.model.DestinoRetiro;
import com.nexora.sport.model.TipoMovimientoEfectivo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Hibernate 6 creo CHECKs sobre movimientos_efectivo.tipo y .destino con los valores que tenian
 * los enums al crear la tabla, y ddl-auto=update no los actualiza. Sin esto, guardar una
 * DEVOLUCION o un retiro con destino OTRO truena con "violates check constraint".
 *
 * Mismo patron que NotificacionTipoCheckMigration: al arrancar compara cada CHECK contra su enum
 * y solo si le falta algun valor lo reemplaza. Idempotente y nunca impide el arranque.
 */
@Component
@Order(1)
public class MovimientoEfectivoChecksMigration implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(MovimientoEfectivoChecksMigration.class);
    private static final String TABLA = "movimientos_efectivo";

    private final JdbcTemplate jdbc;

    public MovimientoEfectivoChecksMigration(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        actualizar("tipo", Arrays.stream(TipoMovimientoEfectivo.values()).map(Enum::name).toList());
        actualizar("destino", Arrays.stream(DestinoRetiro.values()).map(Enum::name).toList());
    }

    private void actualizar(String columna, List<String> valores) {
        try {
            List<Map<String, Object>> deColumna = jdbc.queryForList(
                    "select con.conname as nombre, pg_get_constraintdef(con.oid) as definicion " +
                    "from pg_constraint con join pg_class rel on rel.oid = con.conrelid " +
                    "where rel.relname = ? and con.contype = 'c'", TABLA).stream()
                    .filter(c -> String.valueOf(c.get("definicion")).matches("(?s).*\\(\\(?" + columna + "\\)?::text.*"))
                    .toList();
            boolean alDia = deColumna.size() == 1 && valores.stream()
                    .allMatch(v -> String.valueOf(deColumna.get(0).get("definicion")).contains("'" + v + "'"));
            if (alDia) return;

            for (Map<String, Object> c : deColumna) {
                jdbc.execute("alter table " + TABLA + " drop constraint if exists \"" + c.get("nombre") + "\"");
            }
            String lista = valores.stream().map(v -> "'" + v + "'").collect(Collectors.joining(","));
            jdbc.execute("alter table " + TABLA + " add constraint " + TABLA + "_" + columna + "_check check (" + columna + " in (" + lista + "))");
            log.info("CHECK de {}.{} actualizado con {} valores", TABLA, columna, valores.size());
        } catch (Exception e) {
            log.error("No se pudo actualizar el CHECK de {}.{}: {}", TABLA, columna, e.getMessage());
        }
    }
}
