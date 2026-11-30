package com.juryopt.orchestrator.controller;

import com.juryopt.orchestrator.dto.AssignmentRequestDto;
import com.juryopt.orchestrator.dto.AssignmentResponseDto;
import com.juryopt.orchestrator.service.AssignmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/defenses")
@Tag(name = "Defense Assignments", description = "Affectation et déplacement manuel d'une soutenance")
public class DefenseAssignmentController {

    private final AssignmentService assignmentService;

    public DefenseAssignmentController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @PutMapping("/{id}/assignment")
    @Operation(summary = "Affecter ou déplacer une soutenance vers un créneau et une salle")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Affectation enregistrée"),
            @ApiResponse(responseCode = "400", description = "Données d'entrée invalides"),
            @ApiResponse(responseCode = "404", description = "Demande ou créneau introuvable"),
            @ApiResponse(responseCode = "422", description = "Statut invalide, créneau indisponible, enseignant indisponible ou conflit sur la demande"),
            @ApiResponse(responseCode = "503", description = "Service d'optimisation gRPC indisponible")
    })
    public ResponseEntity<AssignmentResponseDto> assign(
            @PathVariable Long id,
            @Valid @RequestBody AssignmentRequestDto request) {
        return ResponseEntity.ok(assignmentService.assign(id, request));
    }
}