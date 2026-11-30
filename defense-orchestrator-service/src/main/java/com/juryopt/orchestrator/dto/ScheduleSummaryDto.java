package com.juryopt.orchestrator.dto;

import com.juryopt.orchestrator.domain.DefenseSchedule;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

public record ScheduleSummaryDto(
        @Schema(example = "1")
        Long id,

        @Schema(example = "2026-11-30T10:15:00")
        LocalDateTime createdAt,

        @Schema(example = "DRAFT")
        ScheduleStatus status,

        @Schema(example = "5")
        int totalAssigned,

        @Schema(example = "1")
        int conflictCount,

        @Schema(example = "0.25")
        double balanceScore
) {
    public static ScheduleSummaryDto from(DefenseSchedule entity) {
        return new ScheduleSummaryDto(
                entity.getId(),
                entity.getCreatedAt(),
                entity.getStatus(),
                entity.getTotalAssigned(),
                entity.getConflictCount(),
                entity.getBalanceScore()
        );
    }
}