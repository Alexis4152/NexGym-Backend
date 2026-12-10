package com.nexora.sport.service;

import com.nexora.sport.dto.DisciplinaDto;
import com.nexora.sport.dto.DisciplinaRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.FieldConflictException;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DisciplinaService {

    private final DisciplinaRepository disciplinaRepository;
    private final CentroRepository centroRepository;
    private final TenantScope tenantScope;
    private final NotificacionService notificacionService;

    public DisciplinaService(DisciplinaRepository disciplinaRepository, CentroRepository centroRepository,
                              TenantScope tenantScope, NotificacionService notificacionService) {
        this.disciplinaRepository = disciplinaRepository;
        this.centroRepository = centroRepository;
        this.tenantScope = tenantScope;
        this.notificacionService = notificacionService;
    }

    @Transactional(readOnly = true)
    public PageResponse<DisciplinaDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(disciplinaRepository.findByCentroId(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public List<DisciplinaDto> listarActivas(Usuario actor) {
        return disciplinaRepository.findByCentroIdAndActivoTrue(tenantScope.scopeId(actor)).stream()
                .map(this::toDto).toList();
    }

    private Disciplina buscar(Long id) {
        return disciplinaRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Disciplina no encontrada"));
    }

    /** Solo registros del centro de quien opera (hallazgo C1). */
    private Disciplina buscarDelCentro(Usuario actor, Long id) {
        Disciplina r = buscar(id);
        AlcanceCentro.exigir(r.getCentro(), tenantScope.scopeId(actor), "Disciplina no encontrada");
        return r;
    }

    @Transactional
    public DisciplinaDto crear(Usuario actor, DisciplinaRequest request) {
        Long centroId = tenantScope.scopeId(actor);
        if (disciplinaRepository.existsByCentroIdAndNombreIgnoreCase(centroId, request.nombre())) {
            throw new FieldConflictException("nombre", "Ya existe una disciplina con ese nombre");
        }
        Disciplina d = new Disciplina();
        d.setCentro(centroRepository.getReferenceById(centroId));
        aplicar(d, request);
        d = disciplinaRepository.save(d);
        notificacionService.notificarAdminDisciplinaNueva(d);
        return toDto(d);
    }

    @Transactional
    public DisciplinaDto actualizar(Usuario actor, Long id, DisciplinaRequest request) {
        Disciplina d = buscarDelCentro(actor, id);
        aplicar(d, request);
        return toDto(disciplinaRepository.save(d));
    }

    @Transactional
    public void desactivar(Usuario actor, Long id) {
        Disciplina d = buscarDelCentro(actor, id);
        d.setActivo(false);
        disciplinaRepository.save(d);
    }

    private void aplicar(Disciplina d, DisciplinaRequest request) {
        // La disciplina es solo informativa: el tipo de acceso (libre/clases/ambas) y su horario
        // viven en el plan (ver MembresiaPlan#tipoAcceso); la clase define su cupo e instalacion.
        d.setNombre(request.nombre());
        d.setDescripcion(request.descripcion());
        d.setIcono(request.icono());
        d.setColor(request.color());
    }

    public DisciplinaDto toDto(Disciplina d) {
        return new DisciplinaDto(d.getId(), d.getNombre(), d.getDescripcion(), d.getIcono(), d.getColor(), d.isActivo());
    }
}
