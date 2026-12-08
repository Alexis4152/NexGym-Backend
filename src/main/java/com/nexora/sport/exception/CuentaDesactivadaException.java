package com.nexora.sport.exception;

/**
 * La cuenta del usuario fue desactivada (o borrada) estando la sesion abierta. Se usa en el flujo
 * de refresh para que el frontend reciba la misma senal (CUENTA_DESACTIVADA) que emite JwtAuthFilter
 * y muestre el aviso + mande al login, en vez de un cierre de sesion silencioso.
 */
public class CuentaDesactivadaException extends RuntimeException {
    public CuentaDesactivadaException(String message) {
        super(message);
    }
}
