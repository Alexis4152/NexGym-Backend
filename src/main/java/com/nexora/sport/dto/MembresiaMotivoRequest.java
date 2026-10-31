package com.nexora.sport.dto;

import jakarta.validation.constraints.*;

import jakarta.validation.constraints.NotBlank;

/** Usado para suspender y para cancelar: ambas acciones exigen que quien la ejecuta la justifique. */
public record MembresiaMotivoRequest(@NotBlank @Size(max = 300) String motivo) {}
