package com.juryopt.orchestrator.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.dto.AssignmentResponseDto;
import com.juryopt.orchestrator.dto.ConflictDto;
import com.juryopt.orchestrator.dto.DefenseResponseDto;
import com.juryopt.orchestrator.exception.AssignmentConflictException;
import com.juryopt.orchestrator.exception.GlobalExceptionHandler;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.service.AssignmentService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DefenseAssignmentController.class)
@Import(GlobalExceptionHandler.class)
class AssignmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AssignmentService assignmentService;

    @Test
    void putAssignment_whenValid_shouldReturn200() throws Exception {
        DefenseResponseDto defenseDto = new DefenseResponseDto(
                1L, "ETU-2026-001", "Alice", "Sujet IA",
                "PROF-01", "PROF-02", "PROF-03",
                DefenseStatus.SCHEDULED, "CLR-1", null,
                "2026-12-08_09:00", "SALLE-A1"
        );
        when(assignmentService.assign(eq(1L), any()))
                .thenReturn(new AssignmentResponseDto(defenseDto, List.of()));

        String payload = """
                {
                  "slotCode": "2026-12-08_09:00",
                  "roomCode": "SALLE-A1"
                }
                """;

        mockMvc.perform(put("/api/v1/defenses/1/assignment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defense.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.defense.assignedSlotCode").value("2026-12-08_09:00"))
                .andExpect(jsonPath("$.remainingConflicts").isEmpty());
    }

    @Test
    void putAssignment_whenBodyInvalid_shouldReturn400() throws Exception {
        String invalidPayload = """
                {
                  "slotCode": "mauvais-format",
                  "roomCode": "salle1"
                }
                """;

        mockMvc.perform(put("/api/v1/defenses/1/assignment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    void putAssignment_whenNotFound_shouldReturn404() throws Exception {
        when(assignmentService.assign(eq(99L), any()))
                .thenThrow(new ResourceNotFoundException("Demande introuvable"));

        String payload = """
                {
                  "slotCode": "2026-12-08_09:00",
                  "roomCode": "SALLE-A1"
                }
                """;

        mockMvc.perform(put("/api/v1/defenses/99/assignment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void putAssignment_whenConflict_shouldReturn422WithConflictsArray() throws Exception {
        ConflictDto conflict = new ConflictDto(
                "ROOM_DOUBLE_BOOKING", "2026-12-08_09:00", "SALLE-A1", List.of("1", "2")
        );
        when(assignmentService.assign(eq(1L), any()))
                .thenThrow(new AssignmentConflictException(List.of(conflict), "Conflit détecté"));

        String payload = """
                {
                  "slotCode": "2026-12-08_09:00",
                  "roomCode": "SALLE-A1"
                }
                """;

        mockMvc.perform(put("/api/v1/defenses/1/assignment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.conflicts[0].type").value("ROOM_DOUBLE_BOOKING"))
                .andExpect(jsonPath("$.conflicts[0].requestIds[0]").value("1"));
    }
}