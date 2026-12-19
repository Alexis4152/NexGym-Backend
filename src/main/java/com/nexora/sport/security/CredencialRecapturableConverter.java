package com.nexora.sport.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Como {@link EncryptedStringConverter}, pero para credenciales que el usuario puede volver a
 * capturar (hoy: la contrasena SMTP de {@link com.nexora.sport.model.MailConfig}). Si el valor
 * guardado no se puede descifrar (APP_ENCRYPTION_KEY cambio, o la BD viene de otro ambiente), se
 * lee como vacio en vez de tronar: "Correo del sistema" carga y pide volver a escribir la
 * contrasena, que se guarda con la llave actual. Mientras tanto el correo no sale (sin contrasena
 * la cuenta no esta lista) y queda un aviso en el log.
 *
 * No usar para datos que no se pueden recapturar (p. ej. solicitudes ARCO): ahi se queda
 * {@link EncryptedStringConverter}, que falla en vez de ocultar el problema.
 */
@Converter
@Component
public class CredencialRecapturableConverter implements AttributeConverter<String, String> {

    private static final Logger log = LoggerFactory.getLogger(CredencialRecapturableConverter.class);

    private final CredentialEncryptionService encryptionService;

    public CredencialRecapturableConverter(CredentialEncryptionService encryptionService) {
        this.encryptionService = encryptionService;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return (attribute == null || attribute.isBlank()) ? attribute : encryptionService.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) return dbData;
        try {
            return encryptionService.decrypt(dbData);
        } catch (IllegalStateException e) {
            log.warn("No se pudo descifrar una credencial guardada (¿cambio APP_ENCRYPTION_KEY?): "
                    + "se toma como vacia; hay que volver a capturarla en Correo del sistema");
            return null;
        }
    }
}
