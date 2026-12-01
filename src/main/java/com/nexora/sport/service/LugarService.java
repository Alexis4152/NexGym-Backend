package com.nexora.sport.service;

import com.nexora.sport.dto.LugarDto;
import com.nexora.sport.dto.LugarRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.model.Sucursal;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.Lugar;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.repository.LugarRepository;
import com.nexora.sport.repository.SucursalRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class LugarService {

    private final LugarRepository lugarRepository;
    private final SucursalRepository sucursalRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;
    private final BloqueoFilas bloqueoFilas;

    public LugarService(LugarRepository lugarRepository, SucursalRepository sucursalRepository,
                         DisciplinaRepository disciplinaRepository, CentroRepository centroRepository,
                         TenantScope tenantScope, BloqueoFilas bloqueoFilas) {
        this.lugarRepository = lugarRepository;
        this.sucursalRepository = sucursalRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
        this.bloqueoFilas = bloqueoFilas;
    }

    @Transactional(readOnly = true)
    public PageResponse<LugarDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(lugarRepository.findByCentroId(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public List<LugarDto> listarActivos(Usuario actor, Long sucursalId, Long disciplinaId) {
        return lugarRepository.buscarActivos(tenantScope.scopeId(actor), sucursalId, disciplinaId).stream()
                .map(this::toDto).toList();
    }

    private Lugar buscar(Long id) {
        return lugarRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Lugar no encontrado"));
    }

    /** Solo registros del centro de quien opera (hallazgo C1). */
    private Lugar buscarDelCentro(Usuario actor, Long id) {
        Lugar r = buscar(id);
        AlcanceCentro.exigir(r.getCentro(), tenantScope.scopeId(actor), "Lugar no encontrado");
        return r;
    }

    @Transactional
    public LugarDto crear(Usuario actor, LugarRequest request) {
        Lugar l = new Lugar();
        l.setCentro(centroRepository.getReferenceById(tenantScope.scopeId(actor)));
        aplicar(l, request);
        return toDto(lugarRepository.save(l));
    }

    @Transactional
    public LugarDto actualizar(Usuario actor, Long id, LugarRequest request) {
        Lugar l = buscarDelCentro(actor, id);
        aplicar(l, request);
        return toDto(lugarRepository.save(l));
    }

    @Transactional
    public void desactivar(Usuario actor, Long id) {
        Lugar l = buscarDelCentro(actor, id);
        l.setActivo(false);
        lugarRepository.save(l);
    }

    private void aplicar(Lugar l, LugarRequest request) {
        // Bloquear la sucursal serializa altas/ediciones simultaneas de sus instalaciones: sin
        // esto, dos personas guardando "Edificio A" al mismo tiempo pasarian ambas la validacion.
        Sucursal sucursal = bloqueoFilas.bloquear(Sucursal.class, request.sucursalId(), "Sucursal no encontrada");
        Long centroId = l.getCentro().getId();
        AlcanceCentro.exigir(sucursal.getCentro(), centroId, "Sucursal no encontrada");
        validarNoDuplicado(l.getId(), sucursal.getId(), request);
        l.setSucursal(sucursal);
        l.setNombre(request.nombre());
        boolean mismaSucursal = request.usaDireccionSucursal() == null || request.usaDireccionSucursal();
        l.setUsaDireccionSucursal(mismaSucursal);
        l.setDireccion(mismaSucursal ? null : blankToNull(request.direccion()));
        if (!mismaSucursal && l.getDireccion() == null) {
            throw new FieldConflictException("direccion", "Escribe la dirección de la instalación o elige el domicilio de la sucursal");
        }
        l.setIndicacion(blankToNull(request.indicacion()));
        l.setNotas(request.notas());
        l.setCapacidadMaxima(request.capacidadMaxima());
        Set<Disciplina> disciplinas = new HashSet<>();
        if (request.disciplinaIds() != null) {
            for (Long disciplinaId : request.disciplinaIds()) {
                Disciplina d = disciplinaRepository.findById(disciplinaId)
                        .orElseThrow(() -> new ResourceNotFoundException("Disciplina no encontrada"));
                AlcanceCentro.exigir(d.getCentro(), centroId, "Disciplina no encontrada");
                disciplinas.add(d);
            }
        }
        l.setDisciplinas(disciplinas);
    }

    /** En una misma sucursal no puede haber dos instalaciones activas con el mismo nombre ni con la
     * misma direccion. La comparacion ignora mayusculas, acentos y espacios de mas ("Edificio A",
     * "edificio  a" y "Edifício A" son la misma). */
    private void validarNoDuplicado(Long idActual, Long sucursalId, LugarRequest request) {
        String nombre = normalizar(request.nombre());
        // Con el domicilio de la sucursal varias instalaciones comparten direccion: ahi no aplica.
        boolean mismaSucursal = request.usaDireccionSucursal() == null || request.usaDireccionSucursal();
        String direccion = mismaSucursal ? "" : normalizar(request.direccion());
        for (Lugar otro : lugarRepository.findBySucursalIdAndActivoTrue(sucursalId)) {
            if (otro.getId().equals(idActual)) continue;
            if (nombre.equals(normalizar(otro.getNombre()))) {
                throw new FieldConflictException("nombre",
                        "Ya existe la instalacion \"" + otro.getNombre() + "\" en esta sucursal. Usa un nombre diferente.");
            }
            if (!direccion.isEmpty() && !otro.isUsaDireccionSucursal() && direccion.equals(normalizar(otro.getDireccion()))) {
                throw new FieldConflictException("direccion",
                        "La instalacion \"" + otro.getNombre() + "\" ya tiene esa direccion. Usa una direccion diferente.");
            }
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String normalizar(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase().trim().replaceAll("\\s+", " ");
    }

    public LugarDto toDto(Lugar l) {
        return new LugarDto(
                l.getId(), l.getSucursal().getId(), l.getSucursal().getNombre(),
                l.getNombre(), l.getDireccion(), l.getNotas(), l.getCapacidadMaxima(), l.isActivo(),
                l.getDisciplinas().stream().map(Disciplina::getId).collect(Collectors.toSet()),
                l.getDisciplinas().stream().map(Disciplina::getNombre).collect(Collectors.toSet()),
                l.isUsaDireccionSucursal(), l.getIndicacion(), l.getSucursal().getDireccion(), l.ubicacion()
        );
    }
}
