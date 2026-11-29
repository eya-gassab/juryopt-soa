package com.juryopt.orchestrator.dto;

import com.juryopt.orchestrator.domain.Teacher;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Réponse représentant un enseignant")
public record TeacherResponseDto(
        @Schema(description = "Identifiant technique", example = "1")
        Long id,

        @Schema(description = "Code unique de l'enseignant", example = "PROF-01")
        String code,

        @Schema(description = "Nom complet de l'enseignant", example = "Sami Trabelsi")
        String fullName,

        @Schema(description = "Adresse e-mail de l'enseignant", example = "sami.trabelsi@fsm-demo.example", nullable = true)
        String email
) {

    public static TeacherResponseDto from(Teacher teacher) {
        return new TeacherResponseDto(
                teacher.getId(),
                teacher.getCode(),
                teacher.getFullName(),
                teacher.getEmail()
        );
    }
}