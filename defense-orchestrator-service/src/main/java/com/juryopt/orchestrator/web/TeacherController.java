package com.juryopt.orchestrator.web;

import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.TeacherResponseDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityResponseDto;
import com.juryopt.orchestrator.service.TeacherService;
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
@RequestMapping("/api/v1/teachers")
@Tag(name = "Enseignants", description = "Gestion des enseignants et de leurs indisponibilités")
public class TeacherController {

    private final TeacherService teacherService;

    public TeacherController(TeacherService teacherService) {
        this.teacherService = teacherService;
    }

    @PostMapping
    @Operation(summary = "Créer un enseignant", description = "Enregistre une nouvelle fiche enseignant.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Enseignant créé"),
            @ApiResponse(responseCode = "400", description = "Données d'entrée invalides"),
            @ApiResponse(responseCode = "409", description = "Code enseignant déjà existant")
    })
    public ResponseEntity<TeacherResponseDto> createTeacher(@Valid @RequestBody TeacherRequestDto request) {
        TeacherResponseDto created = teacherService.createTeacher(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{code}")
                .buildAndExpand(created.code())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(summary = "Lister les enseignants", description = "Retourne la liste des enseignants triée par code croissant.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Liste des enseignants récupérée")
    })
    public ResponseEntity<List<TeacherResponseDto>> getAllTeachers() {
        return ResponseEntity.ok(teacherService.findAllTeachers());
    }

    @GetMapping("/{code}")
    @Operation(summary = "Consulter un enseignant", description = "Retourne la fiche d'un enseignant à partir de son code.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Enseignant trouvé"),
            @ApiResponse(responseCode = "404", description = "Enseignant introuvable")
    })
    public ResponseEntity<TeacherResponseDto> getTeacherByCode(@PathVariable String code) {
        return ResponseEntity.ok(teacherService.findTeacherByCode(code));
    }

    @PostMapping("/{code}/unavailabilities")
    @Operation(
            summary = "Ajouter une indisponibilité",
            description = "Déclare un créneau d'indisponibilité pour un enseignant donné."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Indisponibilité créée"),
            @ApiResponse(responseCode = "400", description = "Format de créneau invalide"),
            @ApiResponse(responseCode = "404", description = "Enseignant introuvable"),
            @ApiResponse(responseCode = "409", description = "Indisponibilité déjà déclarée pour ce créneau")
    })
    public ResponseEntity<UnavailabilityResponseDto> addUnavailability(
            @PathVariable String code,
            @Valid @RequestBody UnavailabilityRequestDto request
    ) {
        UnavailabilityResponseDto created = teacherService.addUnavailability(code, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{code}/unavailabilities")
    @Operation(
            summary = "Lister les indisponibilités d'un enseignant",
            description = "Retourne les indisponibilités d'un enseignant triées par code de créneau croissant."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Liste des indisponibilités récupérée"),
            @ApiResponse(responseCode = "404", description = "Enseignant introuvable")
    })
    public ResponseEntity<List<UnavailabilityResponseDto>> getUnavailabilities(@PathVariable String code) {
        return ResponseEntity.ok(teacherService.findUnavailabilitiesByTeacherCode(code));
    }

    @DeleteMapping("/{code}/unavailabilities/{id}")
    @Operation(
            summary = "Supprimer une indisponibilité",
            description = "Supprime une indisponibilité appartenant à l'enseignant indiqué."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Indisponibilité supprimée"),
            @ApiResponse(responseCode = "404", description = "Enseignant ou indisponibilité introuvable")
    })
    public ResponseEntity<Void> deleteUnavailability(
            @PathVariable String code,
            @PathVariable Long id
    ) {
        teacherService.deleteUnavailability(code, id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}