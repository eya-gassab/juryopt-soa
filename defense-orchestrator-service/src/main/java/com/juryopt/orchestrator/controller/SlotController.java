package com.juryopt.orchestrator.controller;

import com.juryopt.orchestrator.dto.SlotBatchRequestDto;
import com.juryopt.orchestrator.dto.SlotBatchResponseDto;
import com.juryopt.orchestrator.dto.SlotRequestDto;
import com.juryopt.orchestrator.dto.SlotResponseDto;
import com.juryopt.orchestrator.service.SlotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/slots")
@Tag(name = "Slots", description = "Gestion des créneaux et salles disponibles")
public class SlotController {

    private final SlotService slotService;

    public SlotController(SlotService slotService) {
        this.slotService = slotService;
    }

    @PostMapping
    @Operation(summary = "Créer un créneau/salle disponible")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Créneau créé (en-tête Location renseigné)"),
            @ApiResponse(responseCode = "400", description = "Données d'entrée invalides"),
            @ApiResponse(responseCode = "409", description = "Le couple (créneau, salle) existe déjà")
    })
    public ResponseEntity<SlotResponseDto> create(@Valid @RequestBody SlotRequestDto request) {
        SlotResponseDto created = slotService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PostMapping("/batches")
    @Operation(summary = "Générer un lot de créneaux à partir de dates, horaires et salles")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Lot généré avec statistiques de création et doublons ignorés"),
            @ApiResponse(responseCode = "400", description = "Paramètres invalides ou limites dépassées")
    })
    public ResponseEntity<SlotBatchResponseDto> createBatch(@Valid @RequestBody SlotBatchRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(slotService.createBatch(request));
    }

    @GetMapping
    @Operation(summary = "Lister tous les créneaux")
    @ApiResponse(responseCode = "200", description = "Liste des créneaux retournée")
    public ResponseEntity<List<SlotResponseDto>> findAll() {
        return ResponseEntity.ok(slotService.findAll());
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Supprimer un créneau")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Créneau supprimé"),
            @ApiResponse(responseCode = "404", description = "Créneau introuvable"),
            @ApiResponse(responseCode = "422", description = "Créneau déjà affecté à une demande SCHEDULED ou PUBLISHED")
    })
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        slotService.delete(id);
        return ResponseEntity.noContent().build();
    }
}