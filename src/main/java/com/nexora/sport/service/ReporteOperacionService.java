package com.nexora.sport.service;

import com.nexora.sport.dto.reportes.OperacionUsuarioDto;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.PagoMembresiaRepository;
import com.nexora.sport.repository.VentaRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.nexora.sport.service.ReporteUtils.*;

/**
 * Operacion por usuario (reporte "operacion-usuarios" de ReporteCatalogoService). Las demas
 * vistas de Operacion (asistencias, ocupacion, instructores) ahora las calcula el catalogo con SQL.
 */
@Service
public class ReporteOperacionService {

    private final VentaRepository ventaRepository;
    private final PagoMembresiaRepository pagoMembresiaRepository;
    private final TenantScope tenantScope;

    public ReporteOperacionService(VentaRepository ventaRepository, PagoMembresiaRepository pagoMembresiaRepository, TenantScope tenantScope) {
        this.ventaRepository = ventaRepository;
        this.pagoMembresiaRepository = pagoMembresiaRepository;
        this.tenantScope = tenantScope;
    }

    /** "Operaciones por usuario" (seccion 14): staff administrativo (ventas + pagos registrados), NO instructores. */
    @Transactional(readOnly = true)
    public List<OperacionUsuarioDto> operacionesPorUsuario(Usuario actor, LocalDate from, LocalDate to) {
        Long centroId = tenantScope.scopeId(actor);
        Map<Long, String> nombres = new LinkedHashMap<>();
        Map<Long, long[]> conteos = new HashMap<>(); // [ventas, pagos]
        Map<Long, BigDecimal[]> montos = new HashMap<>(); // [totalVentas, totalPagos]

        for (Object[] r : ventaRepository.operacionesPorUsuario(centroId, from.atStartOfDay(), to.plusDays(1).atStartOfDay())) {
            Long id = (Long) r[0];
            nombres.put(id, (String) r[1]);
            conteos.computeIfAbsent(id, k -> new long[2])[0] = toLong(r[2]);
            montos.computeIfAbsent(id, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO})[0] = toBigDecimal(r[3]);
        }
        for (Object[] r : pagoMembresiaRepository.operacionesPorUsuario(centroId, from, to)) {
            Long id = (Long) r[0];
            nombres.put(id, (String) r[1]);
            conteos.computeIfAbsent(id, k -> new long[2])[1] = toLong(r[2]);
            montos.computeIfAbsent(id, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO})[1] = toBigDecimal(r[3]);
        }

        List<OperacionUsuarioDto> resultado = nombres.entrySet().stream().map(e -> {
            long[] c = conteos.getOrDefault(e.getKey(), new long[2]);
            BigDecimal[] m = montos.getOrDefault(e.getKey(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            return new OperacionUsuarioDto(e.getKey(), e.getValue(), c[0], m[0], c[1], m[1]);
        }).collect(Collectors.toList());
        resultado.sort((a, b) -> b.totalVentas().add(b.totalPagos()).compareTo(a.totalVentas().add(a.totalPagos())));
        return resultado;
    }
}
