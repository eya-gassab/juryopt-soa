package com.juryopt.orchestrator.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "Requête de création d'un enseignant")
public record TeacherRequestDto(
        @Schema(description = "Code unique de l'enseignant", example = "PROF-01")
        @NotBlank(message = "Le code enseignant est obligatoire.")
        @Pattern(regexp = "^PROF-\\d{2,4}$", message = "Le code enseignant doit respecter le format PROF-XX (2 à 4 chiffres).")
        String code,

        @Schema(description = "Nom complet de l'enseignant", example = "Sami Trabelsi")
        @NotBlank(message = "Le nom complet de l'enseignant est obligatoire.")
        @Size(max = 120, message = "Le nom complet ne doit pas dépasser 120 caractères.")
        String fullName,

        @Schema(description = "Adresse e-mail professionnelle optionnelle", example = "sami.trabelsi@fsm-demo.example", nullable = true)
        @Email(message = "L'adresse e-mail doit être valide.")
        @Size(max = 120, message = "L'adresse e-mail ne doit pas dépasser 120 caractères.")
        String email
) {
}