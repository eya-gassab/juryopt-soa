package com.juryopt.orchestrator.exception;

import com.juryopt.orchestrator.dto.ConflictDto;
import java.util.List;

public class AssignmentConflictException extends BusinessRuleException {

    private final List<ConflictDto> conflicts;

    public AssignmentConflictException(List<ConflictDto> conflicts, String message) {
        super(message);
        this.conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
    }

    public List<ConflictDto> getConflicts() {
        return conflicts;
    }
}