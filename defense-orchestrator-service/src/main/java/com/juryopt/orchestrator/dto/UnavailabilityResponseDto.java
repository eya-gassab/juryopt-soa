package com.juryopt.orchestrator.dto;

import com.juryopt.orchestrator.domain.TeacherUnavailability;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Réponse représentant une indisponibilité d'enseignant")
public record UnavailabilityResponseDto(
        @Schema(description = "Identifiant de l'indisponibilité", example = "10")
        Long id,

        @Schema(description = "Code de l'enseignant", example = "PROF-01")
        String teacherCode,

        @Schema(description = "Code du créneau horaire", example = "2026-12-08_09:00")
        String slotCode
) {

    public static UnavailabilityResponseDto from(TeacherUnavailability unavailability) {
        return new UnavailabilityResponseDto(
                unavailability.getId(),
                unavailability.getTeacherCode(),
                unavailability.getSlotCode()
        );
    }
}