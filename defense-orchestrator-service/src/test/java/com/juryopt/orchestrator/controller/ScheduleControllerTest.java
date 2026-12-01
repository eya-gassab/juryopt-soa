package com.juryopt.orchestrator.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import com.juryopt.orchestrator.dto.MoveDto;
import com.juryopt.orchestrator.dto.OptimizationRunResponseDto;
import com.juryopt.orchestrator.dto.OptimizationStepDto;
import com.juryopt.orchestrator.dto.ProposedAssignmentDto;
import com.juryopt.orchestrator.dto.PublishedDefenseDto;
import com.juryopt.orchestrator.dto.ScheduleEvaluationResponseDto;
import com.juryopt.orchestrator.dto.SchedulePublicationResponseDto;
import com.juryopt.orchestrator.dto.ScheduleSummaryDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.ExternalServiceUnavailableException;
import com.juryopt.orchestrator.exception.GlobalExceptionHandler;
import com.juryopt.orchestrator.service.ScheduleWorkflowService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ScheduleController.class)
@Import(GlobalExceptionHandler.class)
class ScheduleControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ScheduleWorkflowService scheduleWorkflowService;

    @Test
    void getSchedules_shouldReturnOrderedList() throws Exception {
        ScheduleSummaryDto newest = new ScheduleSummaryDto(
                2L, LocalDateTime.of(2026, 11, 30, 10, 0), ScheduleStatus.DRAFT, 3, 1, 0.2
        );
        ScheduleSummaryDto older = new ScheduleSummaryDto(
                1L, LocalDateTime.of(2026, 11, 29, 10, 0), ScheduleStatus.PUBLISHED, 3, 0, 0.1
        );
        when(scheduleWorkflowService.listSchedules()).thenReturn(List.of(newest, older));

        mockMvc.perform(get("/api/v1/schedules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[1].id").value(1));
    }

    @Test
    void getSchedules_whenEmpty_shouldReturn200EmptyArray() throws Exception {
        when(scheduleWorkflowService.listSchedules()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/schedules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void postOptimizationRuns_shouldReturn201WithSteps() throws Exception {
        OptimizationRunResponseDto response = new OptimizationRunResponseDto(
                1L, LocalDateTime.of(2026, 11, 26, 21, 0),
                ScheduleStatus.DRAFT, false, 1, 0, 0.0,
                List.of(new OptimizationStepDto("COMPLETED", 3, 1, 0, 0.0)),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
        );
        when(scheduleWorkflowService.runOptimization()).thenReturn(response);

        mockMvc.perform(post("/api/v1/schedules/optimization-runs"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.steps[0].stage").value("COMPLETED"));
    }

    @Test
    void postEvaluations_shouldReturn200WhenValid() throws Exception {
        when(scheduleWorkflowService.evaluateSchedule(any()))
                .thenReturn(new ScheduleEvaluationResponseDto(true, 0, List.of()));

        String payload = """
                {
                  "assignments": [
                    {
                      "requestId": "1",
                      "slotCode": "2026-06-15_09:00",
                      "roomCode": "SALLE-A1",
                      "supervisorCode": "PROF-01",
                      "presidentCode": "PROF-02",
                      "rapporteurCode": "PROF-03"
                    }
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/schedules/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.conflictCount").value(0));
    }

    @Test
    void postEvaluations_whenOptimizerDown_shouldReturn503ProblemDetail() throws Exception {
        when(scheduleWorkflowService.evaluateSchedule(any()))
                .thenThrow(new ExternalServiceUnavailableException("Service gRPC indisponible"));

        String payload = """
                {
                  "assignments": [
                    {
                      "requestId": "1",
                      "slotCode": "2026-06-15_09:00",
                      "roomCode": "SALLE-A1",
                      "supervisorCode": "PROF-01",
                      "presidentCode": "PROF-02",
                      "rapporteurCode": "PROF-03"
                    }
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/schedules/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    void postPublications_whenFallbackRefused_shouldReturn422ProblemDetail() throws Exception {
        when(scheduleWorkflowService.publishSchedule(1L))
                .thenThrow(new BusinessRuleException("Un planning UNOPTIMIZED_FALLBACK ne peut pas être publié."));

        mockMvc.perform(post("/api/v1/schedules/1/publications"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void postPublications_shouldReturn200WhenPublished() throws Exception {
        SchedulePublicationResponseDto response = new SchedulePublicationResponseDto(
                1L, ScheduleStatus.PUBLISHED, 1,
                List.of(new PublishedDefenseDto(1L, "ETU-2026-001", "REG-2026-0001", DefenseStatus.PUBLISHED, false))
        );
        when(scheduleWorkflowService.publishSchedule(1L)).thenReturn(response);

        mockMvc.perform(post("/api/v1/schedules/1/publications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleStatus").value("PUBLISHED"))
                .andExpect(jsonPath("$.defenses[0].registryCode").value("REG-2026-0001"));
    }

    // ---------- Nouveaux tests moves ----------

    @Test
    void postOptimizationRuns_shouldReturnMovedCountAndMovesInJson() throws Exception {
        MoveDto move = new MoveDto(
                1L, "ETU-2026-001",
                "2026-06-15_09:00", "SALLE-A1",
                "2026-06-15_10:00", "SALLE-A2",
                "PROF-02", "PROF-02",
                "PROF-03", "PROF-09"
        );
        OptimizationRunResponseDto response = new OptimizationRunResponseDto(
                2L, LocalDateTime.of(2026, 12, 1, 15, 0),
                ScheduleStatus.DRAFT, false, 1, 0, 0.0,
                List.of(new OptimizationStepDto("COMPLETED", 0, 1, 0, 0.0)),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_10:00", "SALLE-A2", "PROF-01", "PROF-02", "PROF-09")),
                1,
                List.of(move)
        );
        when(scheduleWorkflowService.runOptimization()).thenReturn(response);

        mockMvc.perform(post("/api/v1/schedules/optimization-runs"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movedCount").value(1))
                .andExpect(jsonPath("$.moves[0].requestId").value(1))
                .andExpect(jsonPath("$.moves[0].studentMatricule").value("ETU-2026-001"))
                .andExpect(jsonPath("$.moves[0].oldSlotCode").value("2026-06-15_09:00"))
                .andExpect(jsonPath("$.moves[0].newSlotCode").value("2026-06-15_10:00"))
                .andExpect(jsonPath("$.moves[0].oldRapporteurCode").value("PROF-03"))
                .andExpect(jsonPath("$.moves[0].newRapporteurCode").value("PROF-09"));
    }

    @Test
    void postOptimizationRuns_withNineArgConstructor_shouldDefaultMovedCountToZeroAndEmptyMoves() throws Exception {
        OptimizationRunResponseDto response = new OptimizationRunResponseDto(
                3L, LocalDateTime.of(2026, 12, 1, 15, 0),
                ScheduleStatus.DRAFT, false, 1, 0, 0.0,
                List.of(),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
        );
        when(scheduleWorkflowService.runOptimization()).thenReturn(response);

        mockMvc.perform(post("/api/v1/schedules/optimization-runs"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.movedCount").value(0))
                .andExpect(jsonPath("$.moves").isEmpty());
    }
}