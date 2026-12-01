package com.juryopt.orchestrator.dto;

public record MoveDto(
        Long requestId,
        String studentMatricule,
        String oldSlotCode,
        String oldRoomCode,
        String newSlotCode,
        String newRoomCode,
        String oldPresidentCode,
        String newPresidentCode,
        String oldRapporteurCode,
        String newRapporteurCode
) {
}