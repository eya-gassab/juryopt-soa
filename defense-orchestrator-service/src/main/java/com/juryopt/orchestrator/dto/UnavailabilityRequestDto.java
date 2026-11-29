package com.juryopt.orchestrator.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Requête de déclaration d'une indisponibilité pour un créneau horaire")
public record UnavailabilityRequestDto(
        @Schema(description = "Code du créneau horaire", example = "2026-12-08_09:00")
        @NotBlank(message = "Le code de créneau est obligatoire.")
        @Pattern(
                regexp = "^\\d{4}-\\d{2}-\\d{2}_\\d{2}:\\d{2}$",
                message = "Le code de créneau doit respecter le format AAAA-MM-JJ_HH:MM."
        )
        String slotCode
) {
}