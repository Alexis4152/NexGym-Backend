package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;

public record CategoriaInventarioRequest(@NotBlank @Size(max = 100) String nombre) {}
