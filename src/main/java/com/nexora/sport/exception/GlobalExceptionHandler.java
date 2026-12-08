package com.nexora.sport.exception;

import com.nexora.sport.dto.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(fe -> errors.put(fe.getField(), fe.getDefaultMessage()));
        var primero = ex.getBindingResult().getFieldErrors().stream().findFirst();
        String mensaje = primero.map(fe -> etiqueta(fe.getField()) + ": " + fe.getDefaultMessage()
                        + (errors.size() > 1 ? " (y " + (errors.size() - 1) + " dato(s) mas por corregir)" : ""))
                .orElse("Revisa los datos capturados");
        return ResponseEntity.badRequest().body(ApiResponse.fieldErrors(mensaje, errors));
    }

    @ExceptionHandler(FieldConflictException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleFieldConflict(FieldConflictException ex) {
        return ResponseEntity.badRequest().body(ApiResponse.fieldErrors(ex.getMessage(), Map.of(ex.getField(), ex.getMessage())));
    }

    /** "items[0].costoUnitario" -> "Costo unitario" (para el mensaje general). */
    private static String etiqueta(String campo) {
        String ultimo = campo.substring(campo.lastIndexOf('.') + 1).replaceAll("\\[\\d+]", "");
        String palabras = ultimo.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase();
        return palabras.isEmpty() ? "Dato" : Character.toUpperCase(palabras.charAt(0)) + palabras.substring(1);
    }

    /** Pantalla de kiosco con token revocado o reemplazado: debe volver a vincularse. */
    @ExceptionHandler(com.nexora.sport.service.DispositivoAccesoService.DispositivoNoVinculadoException.class)
    public ResponseEntity<ApiResponse<Void>> handleKioscoNoVinculado(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error(ex.getMessage()));
    }

    /** Ventana de mantenimiento en curso (ver MantenimientoInterceptor): 503 con data.mantenimiento
     *  para que el frontend cierre la sesion y muestre la pantalla de mantenimiento. */
    @ExceptionHandler(MantenimientoActivoException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleMantenimiento(MantenimientoActivoException ex) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mantenimiento", true);
        data.put("fin", ex.getFin());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiResponse<>(false, ex.getMessage(), data));
    }

    /** Cuenta desactivada en caliente (p. ej. en el refresh): 403 con data.code=CUENTA_DESACTIVADA,
     *  la misma senal que emite JwtAuthFilter, para que el frontend muestre el aviso y mande al login. */
    @ExceptionHandler(CuentaDesactivadaException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleCuentaDesactivada(CuentaDesactivadaException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiResponse<>(false, ex.getMessage(), Map.of("code", "CUENTA_DESACTIVADA")));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(ResourceNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
    }

    /** Corte de caja: diferencia grande en un conteo -> el frontend pide reescribir el monto. */
    @ExceptionHandler(DiferenciaGrandeException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleDiferenciaGrande(DiferenciaGrandeException ex) {
        return ResponseEntity.badRequest().body(new ApiResponse<>(false, ex.getMessage(), Map.of("diferenciaGrande", "true")));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(RuntimeException ex) {
        return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadCredentials(BadCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Credenciales invalidas"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiResponse.error("No tienes permiso para esta accion"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUpload(MaxUploadSizeExceededException ex) {
        return ResponseEntity.badRequest().body(ApiResponse.error("El archivo excede el tamano maximo permitido"));
    }

    /** JSON mal formado o un numero que no cabe en su tipo (p. ej. stock = 99999999999): antes
     * caia en el 500 generico. */
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(org.springframework.http.converter.HttpMessageNotReadableException ex) {
        String campo = null;
        if (ex.getCause() instanceof com.fasterxml.jackson.databind.JsonMappingException jme && !jme.getPath().isEmpty()) {
            campo = jme.getPath().get(jme.getPath().size() - 1).getFieldName();
        }
        return ResponseEntity.badRequest().body(ApiResponse.error(campo != null
                ? "El valor de \"" + campo + "\" no es valido o es demasiado grande"
                : "Algun dato no tiene un formato valido"));
    }

    @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    public ResponseEntity<ApiResponse<Void>> handleParametro(Exception ex) {
        return ResponseEntity.badRequest().body(ApiResponse.error("Algun dato no tiene un formato valido o falta"));
    }

    /** Ultima red: si algo se escapo de la validacion de los DTOs (texto mas largo que la columna,
     * numero fuera de rango, obligatorio vacio), se responde 400 legible en vez de un 500. */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrity(org.springframework.dao.DataIntegrityViolationException ex) {
        String detalle = ex.getMostSpecificCause().getMessage();
        log.warn("Dato rechazado por la base: {}", detalle);
        String mensaje = "No se pudo guardar: algun dato no es valido";
        if (detalle != null) {
            if (detalle.contains("value too long")) mensaje = "No se pudo guardar: algun texto es mas largo de lo permitido";
            else if (detalle.contains("numeric field overflow") || detalle.contains("out of range")) mensaje = "No se pudo guardar: alguna cantidad es demasiado grande";
            else if (detalle.contains("null value")) mensaje = "No se pudo guardar: falta un dato obligatorio";
            else if (detalle.contains("ux_asistencias_")) mensaje = "Esa asistencia ya estaba registrada hoy";
            else if (detalle.contains("ux_alumnos_telefono")) mensaje = "Ese teléfono ya es de otro alumno";
            else if (detalle.contains("ux_inscripciones_clase_activa")) mensaje = "El alumno ya tiene ese horario fijo";
            else if (detalle.contains("duplicate key")) mensaje = "No se pudo guardar: ya existe un registro con esos datos";
        }
        return ResponseEntity.badRequest().body(ApiResponse.error(mensaje));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(RuntimeException ex) {
        log.error("Error no controlado", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error("Ocurrio un error inesperado"));
    }
}
