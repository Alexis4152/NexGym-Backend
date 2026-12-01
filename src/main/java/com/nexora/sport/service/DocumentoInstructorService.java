package com.nexora.sport.service;

import com.nexora.sport.dto.DocumentoInstructorDto;
import com.nexora.sport.exception.ResourceNotFoundException;
import com.nexora.sport.model.Disciplina;
import com.nexora.sport.model.DocumentoInstructor;
import com.nexora.sport.model.Instructor;
import com.nexora.sport.repository.DisciplinaRepository;
import com.nexora.sport.repository.DocumentoInstructorRepository;
import com.nexora.sport.repository.InstructorRepository;
import com.nexora.sport.model.Usuario;
import com.nexora.sport.security.TenantScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Set;

/** Diplomas/titulos de un instructor, uno o varios por disciplina que imparte. */
@Service
public class DocumentoInstructorService {

    /** Diploma, constancia o certificado: PDF o imagen escaneada/fotografiada. */
    private static final Set<String> TIPOS_PERMITIDOS = Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");
    private static final long TAMANIO_MAXIMO = 5L * 1024 * 1024; // 5MB

    private final DocumentoInstructorRepository documentoRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final InstructorRepository instructorRepository;
    private final FileStorageService fileStorageService;
    private final TenantScope tenantScope;

    public DocumentoInstructorService(DocumentoInstructorRepository documentoRepository, DisciplinaRepository disciplinaRepository,
                                       InstructorRepository instructorRepository, FileStorageService fileStorageService,
                                       TenantScope tenantScope) {
        this.documentoRepository = documentoRepository;
        this.disciplinaRepository = disciplinaRepository;
        this.instructorRepository = instructorRepository;
        this.fileStorageService = fileStorageService;
        this.tenantScope = tenantScope;
    }

    /** Instructor del centro de quien opera (hallazgo C1). */
    private Instructor instructorDelCentro(Usuario actor, Long instructorId) {
        Instructor instructor = instructorRepository.findById(instructorId)
                .orElseThrow(() -> new ResourceNotFoundException("Instructor no encontrado"));
        AlcanceCentro.exigir(instructor.getCentro(), tenantScope.scopeId(actor), "Instructor no encontrado");
        return instructor;
    }

    @Transactional(readOnly = true)
    public List<DocumentoInstructorDto> listar(Usuario actor, Long instructorId) {
        instructorDelCentro(actor, instructorId);
        return documentoRepository.findByInstructorIdOrderByCreatedAtDesc(instructorId).stream().map(this::toDto).toList();
    }

    /** Un solo diploma/archivo por instructor, sin importar cuantas disciplinas imparta:
     * subir uno nuevo REEMPLAZA al anterior (y a cualquier documento previo a esta regla). */
    @Transactional
    public DocumentoInstructorDto subir(Usuario actor, Long instructorId, MultipartFile file) {
        Instructor instructor = instructorDelCentro(actor, instructorId);

        // Primero se guarda el nuevo: si el archivo no es valido, el anterior se conserva.
        String ruta = fileStorageService.guardar("instructores", instructor.getId(), file, TIPOS_PERMITIDOS, TAMANIO_MAXIMO);

        List<DocumentoInstructor> anteriores = documentoRepository.findByInstructorIdOrderByCreatedAtDesc(instructorId);
        documentoRepository.deleteAll(anteriores);

        DocumentoInstructor documento = new DocumentoInstructor();
        documento.setInstructor(instructor);
        documento.setRuta(ruta);
        documento.setNombreOriginal(file.getOriginalFilename());
        DocumentoInstructorDto dto = toDto(documentoRepository.save(documento));
        anteriores.forEach(d -> fileStorageService.eliminar(d.getRuta()));
        return dto;
    }

    @Transactional
    public void eliminar(Usuario actor, Long instructorId, Long documentoId) {
        instructorDelCentro(actor, instructorId);
        DocumentoInstructor documento = documentoRepository.findById(documentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Documento no encontrado"));
        if (!documento.getInstructor().getId().equals(instructorId)) {
            throw new ResourceNotFoundException("Documento no encontrado");
        }
        documentoRepository.delete(documento);
        fileStorageService.eliminar(documento.getRuta());
    }

    public DocumentoInstructorDto toDto(DocumentoInstructor d) {
        return new DocumentoInstructorDto(
                d.getId(),
                d.getDisciplina() != null ? d.getDisciplina().getId() : null,
                d.getDisciplina() != null ? d.getDisciplina().getNombre() : null,
                d.getRuta(), d.getNombreOriginal(), d.getCreatedAt()
        );
    }
}
