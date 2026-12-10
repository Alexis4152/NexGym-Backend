package com.nexora.sport.service;

import com.nexora.sport.dto.MembresiaPlanDto;
import com.nexora.sport.dto.MembresiaPlanRequest;
import com.nexora.sport.dto.PageResponse;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.MembresiaPlan;
import com.nexora.sport.model.TipoAccesoPlan;
import com.nexora.sport.model.TipoPlanMembresia;
import com.nexora.sport.model.UnidadDuracion;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.repository.CentroRepository;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.repository.MembresiaPlanRepository;
import com.nexora.sport.repository.MembresiaRepository;
import com.nexora.sport.security.TenantScope;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class MembresiaPlanService {

    private final MembresiaPlanRepository membresiaPlanRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final CentroRepository centroRepository;
    private final MembresiaRepository membresiaRepository;
    private final TenantScope tenantScope;
    private final FileStorageService fileStorageService;

    private static final java.util.Set<String> IMAGEN_TIPOS = java.util.Set.of("image/png", "image/jpeg", "image/webp");
    private static final long IMAGEN_MAX = 5L * 1024 * 1024; // 5 MB, igual que las fotos de articulos

    public MembresiaPlanService(MembresiaPlanRepository membresiaPlanRepository, DisciplinaRepository disciplinaRepository,
                                 CentroRepository centroRepository, MembresiaRepository membresiaRepository, TenantScope tenantScope,
                                 FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
        this.membresiaPlanRepository = membresiaPlanRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.centroRepository = centroRepository;
        this.membresiaRepository = membresiaRepository;
        this.tenantScope = tenantScope;
    }

    @Transactional(readOnly = true)
    public PageResponse<MembresiaPlanDto> listar(Usuario actor, Pageable pageable) {
        return PageResponse.of(membresiaPlanRepository.findByCentroId(tenantScope.scopeId(actor), pageable), this::toDto);
    }

    @Transactional(readOnly = true)
    public List<MembresiaPlanDto> listarActivos(Usuario actor) {
        return membresiaPlanRepository.findByCentroIdAndActivoTrue(tenantScope.scopeId(actor)).stream()
                .map(this::toDto).toList();
    }

    public MembresiaPlan buscar(Long id) {
        return membresiaPlanRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Plan no encontrado"));
    }

    /** Igual que buscar(), pero valida que el plan pertenezca al centro del actor (aislamiento multi-tenant). */
    public MembresiaPlan buscarDelCentro(Long id, Long centroId) {
        MembresiaPlan plan = buscar(id);
        if (!plan.getCentro().getId().equals(centroId)) {
            throw new ResourceNotFoundException("Plan no encontrado");
        }
        return plan;
    }

    @Transactional
    public MembresiaPlanDto crear(Usuario actor, MembresiaPlanRequest request) {
        MembresiaPlan plan = new MembresiaPlan();
        plan.setCentro(centroRepository.getReferenceById(tenantScope.scopeId(actor)));
        aplicar(actor, plan, request);
        return toDto(membresiaPlanRepository.save(plan));
    }

    @Transactional
    public MembresiaPlanDto actualizar(Usuario actor, Long id, MembresiaPlanRequest request) {
        MembresiaPlan plan = buscarDelCentro(id, tenantScope.scopeId(actor));
        aplicar(actor, plan, request);
        return toDto(membresiaPlanRepository.save(plan));
    }

    @Transactional
    public void desactivar(Usuario actor, Long id) {
        MembresiaPlan plan = buscarDelCentro(id, tenantScope.scopeId(actor));
        plan.setActivo(false);
        membresiaPlanRepository.save(plan);
    }

    private void aplicar(Usuario actor, MembresiaPlan plan, MembresiaPlanRequest request) {
        TipoPlanMembresia tipo = TipoPlanMembresia.valueOf(request.tipoPlan());

        Integer duracionCantidad = request.duracionCantidad();
        UnidadDuracion duracionUnidad = request.duracionUnidad() != null ? UnidadDuracion.valueOf(request.duracionUnidad()) : null;
        Integer numeroClases = request.numeroClasesIncluidas();

        switch (tipo) {
            case PERIODO -> {
                if (duracionCantidad == null || duracionCantidad <= 0 || duracionUnidad == null) {
                    throw new IllegalArgumentException("Un plan por periodo requiere duracion (cantidad + unidad)");
                }
                numeroClases = null;
            }
            case POR_CLASES -> {
                if (numeroClases == null || numeroClases <= 0) {
                    throw new IllegalArgumentException("Un plan por clases requiere el numero de clases incluidas");
                }
                // duracionCantidad/duracionUnidad quedan libres: vigencia opcional (ver seccion 17).
                if ((duracionCantidad == null) != (duracionUnidad == null)) {
                    throw new IllegalArgumentException("Si defines vigencia para el paquete de clases, indica cantidad y unidad");
                }
            }
            case PASE -> {
                numeroClases = 1; // fijo por definicion: una clase individual.
                duracionCantidad = null;
                duracionUnidad = null;
            }
            case PERSONALIZADO -> {
                if (duracionCantidad == null && numeroClases == null) {
                    throw new IllegalArgumentException("Un plan personalizado requiere al menos duracion o numero de clases");
                }
                if ((duracionCantidad == null) != (duracionUnidad == null)) {
                    throw new IllegalArgumentException("La duracion requiere cantidad y unidad juntas");
                }
            }
        }

        plan.setNombre(request.nombre());
        plan.setTipoPlan(tipo);
        plan.setDuracionCantidad(duracionCantidad);
        plan.setDuracionUnidad(duracionUnidad);
        plan.setNumeroClasesIncluidas(numeroClases);
        plan.setPrecio(request.precio());
        plan.setAccesoCompleto(request.accesoCompleto());
        plan.setPermiteAbonos(request.permiteAbonos());
        plan.setMontoMinimoAbono(request.permiteAbonos() ? request.montoMinimoAbono() : null);
        plan.setLimiteAlumnos(request.limiteAlumnos());
        TopeDescuento.validarConfiguracion(actor, plan.getDescuentoMaximoMonto(), plan.getDescuentoMaximoPorcentaje(),
                request.descuentoMaximoMonto(), request.descuentoMaximoPorcentaje());
        plan.setDescuentoMaximoMonto(request.descuentoMaximoMonto());
        plan.setDescuentoMaximoPorcentaje(request.descuentoMaximoPorcentaje());
        TipoAccesoPlan tipoAcceso = request.tipoAcceso() != null
                ? TipoAccesoPlan.valueOf(request.tipoAcceso()) : TipoAccesoPlan.AMBAS;
        plan.setTipoAcceso(tipoAcceso);
        boolean daLibre = tipoAcceso != TipoAccesoPlan.POR_CLASES;
        boolean todoElDia = !daLibre || request.accesoLibre24h() == null || request.accesoLibre24h();
        if (daLibre && !todoElDia) {
            if (request.accesoLibreApertura() == null || request.accesoLibreCierre() == null) {
                throw new IllegalArgumentException("Indica a qué hora abre y cierra el acceso libre, o elige 24 horas");
            }
            if (request.accesoLibreApertura().equals(request.accesoLibreCierre())) {
                throw new IllegalArgumentException("La hora de apertura y la de cierre no pueden ser iguales (para todo el día elige 24 horas)");
            }
        }
        plan.setAccesoLibre24h(todoElDia);
        plan.setAccesoLibreApertura(daLibre && !todoElDia ? request.accesoLibreApertura() : null);
        plan.setAccesoLibreCierre(daLibre && !todoElDia ? request.accesoLibreCierre() : null);

        boolean congelable = Boolean.TRUE.equals(request.precioCongelable());
        plan.setPrecioCongelable(congelable);
        plan.setCongelacionMeses(congelable ? (request.congelacionMeses() != null ? request.congelacionMeses() : 12) : null);
        if (request.disponibleDesde() != null && request.disponibleHasta() != null
                && request.disponibleHasta().isBefore(request.disponibleDesde())) {
            throw new IllegalArgumentException("La fecha final de disponibilidad no puede ser anterior a la inicial.");
        }
        plan.setDisponibleDesde(request.disponibleDesde());
        plan.setDisponibleHasta(request.disponibleHasta());

        Set<Disciplina> disciplinas = new HashSet<>();
        if (!request.accesoCompleto()) {
            // "Si o si" una disciplina cuando el plan NO es de acceso a todas.
            if (request.disciplinaIds() == null || request.disciplinaIds().isEmpty()) {
                throw new IllegalArgumentException("Selecciona al menos una disciplina (o marca 'acceso a todas las disciplinas').");
            }
            disciplinas.addAll(disciplinaRepository.findAllById(request.disciplinaIds()));
        }
        plan.setDisciplinas(disciplinas);

        if (request.accesoCompleto()) {
            plan.setMaxDisciplinasSeleccionables(null);
        } else if (!disciplinas.isEmpty()) {
            int max = request.maxDisciplinasSeleccionables() != null ? request.maxDisciplinasSeleccionables() : 1;
            if (max < 1 || max > disciplinas.size()) {
                throw new IllegalArgumentException("El maximo de disciplinas seleccionables debe estar entre 1 y " + disciplinas.size());
            }
            plan.setMaxDisciplinasSeleccionables(max);
        } else {
            plan.setMaxDisciplinasSeleccionables(null);
        }
    }

    /** Pone (o reemplaza) la imagen del plan; la anterior se borra del disco. */
    @Transactional
    public MembresiaPlanDto subirImagen(Usuario actor, Long id, org.springframework.web.multipart.MultipartFile file) {
        MembresiaPlan p = buscarDelCentro(id, tenantScope.scopeId(actor));
        String anterior = p.getImagenUrl();
        p.setImagenUrl(fileStorageService.guardar("planes", p.getId(), file, IMAGEN_TIPOS, IMAGEN_MAX));
        membresiaPlanRepository.save(p);
        if (anterior != null) fileStorageService.eliminar(anterior);
        return toDto(p);
    }

    @Transactional
    public MembresiaPlanDto quitarImagen(Usuario actor, Long id) {
        MembresiaPlan p = buscarDelCentro(id, tenantScope.scopeId(actor));
        String anterior = p.getImagenUrl();
        p.setImagenUrl(null);
        membresiaPlanRepository.save(p);
        if (anterior != null) fileStorageService.eliminar(anterior);
        return toDto(p);
    }

    public MembresiaPlanDto toDto(MembresiaPlan p) {
        long inscritos = membresiaRepository.countVigentesPorPlan(p.getId());
        Integer cupoDisponible = p.getLimiteAlumnos() != null ? Math.max(0, p.getLimiteAlumnos() - (int) inscritos) : null;
        return new MembresiaPlanDto(
                p.getId(), p.getNombre(), p.getTipoPlan().name(),
                p.getDuracionCantidad(), p.getDuracionUnidad() != null ? p.getDuracionUnidad().name() : null,
                p.getNumeroClasesIncluidas(), p.getPrecio(), p.isAccesoCompleto(), p.getMaxDisciplinasSeleccionables(),
                p.isPermiteAbonos(), p.getMontoMinimoAbono(), p.getLimiteAlumnos(), inscritos, cupoDisponible, p.isActivo(),
                p.getDisciplinas().stream().map(Disciplina::getId).collect(Collectors.toSet()),
                p.getDisciplinas().stream().map(Disciplina::getNombre).collect(Collectors.toSet()),
                p.getDescuentoMaximoMonto(), p.getDescuentoMaximoPorcentaje(),
                p.getImagenUrl(),
                p.getTipoAcceso() != null ? p.getTipoAcceso().name() : TipoAccesoPlan.AMBAS.name(),
                p.isAccesoLibre24h(), p.getAccesoLibreApertura(), p.getAccesoLibreCierre(), p.horarioAccesoLibre(),
                p.isPrecioCongelable(), p.getCongelacionMeses(), p.getDisponibleDesde(), p.getDisponibleHasta()
        );
    }
}
