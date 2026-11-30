package com.juryopt.orchestrator.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record SlotBatchResponseDto(
        @Schema(example = "8")
        int requested,

        @Schema(example = "6")
        int created,

        @Schema(example = "2")
        int skipped,

        List<SlotResponseDto> slots
) {
}