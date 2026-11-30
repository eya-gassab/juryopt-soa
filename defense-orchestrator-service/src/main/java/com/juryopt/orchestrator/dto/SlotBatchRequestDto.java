package com.juryopt.orchestrator.dto;

import com.juryopt.orchestrator.validation.ValidSlotBatch;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

@ValidSlotBatch
public record SlotBatchRequestDto(
        @Schema(example = "[\"2026-12-08\", \"2026-12-09\"]")
        @NotEmpty(message = "La liste des dates est obligatoire")
        @Size(max = 31, message = "Maximum 31 dates autorisées par lot")
        List<String> dates,

        @Schema(example = "[\"09:00\", \"10:00\"]")
        @NotEmpty(message = "La liste des horaires est obligatoire")
        @Size(max = 24, message = "Maximum 24 horaires autorisés par lot")
        List<String> times,

        @Schema(example = "[\"SALLE-A1\", \"SALLE-A2\"]")
        @NotEmpty(message = "La liste des salles est obligatoire")
        @Size(max = 20, message = "Maximum 20 salles autorisées par lot")
        List<String> rooms
) {
}