package com.nexora.sport.dto;

import java.util.Map;

public record ApiResponse<T>(boolean success, String message, T data) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, null, data);
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, data);
    }

    public static <T> ApiResponse<T> error(String message) {
        return new ApiResponse<>(false, message, null);
    }

    public static ApiResponse<Map<String, String>> fieldErrors(Map<String, String> errors) {
        return new ApiResponse<>(false, "Error de validacion", errors);
    }

    /** Igual que fieldErrors, pero con un mensaje legible: las pantallas que solo muestran
     * "message" dicen que corregir en vez de un "Error de validacion" generico. */
    public static ApiResponse<Map<String, String>> fieldErrors(String message, Map<String, String> errors) {
        return new ApiResponse<>(false, message, errors);
    }
}
