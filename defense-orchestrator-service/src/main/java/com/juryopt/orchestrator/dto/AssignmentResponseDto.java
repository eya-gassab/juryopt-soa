package com.juryopt.orchestrator.dto;

import java.util.List;

public record AssignmentResponseDto(
        DefenseResponseDto defense,
        List<ConflictDto> remainingConflicts
) {
}