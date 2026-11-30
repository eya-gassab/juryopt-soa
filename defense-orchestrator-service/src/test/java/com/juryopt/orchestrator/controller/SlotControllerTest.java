package com.juryopt.orchestrator.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.juryopt.orchestrator.dto.SlotBatchResponseDto;
import com.juryopt.orchestrator.dto.SlotResponseDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.GlobalExceptionHandler;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.service.SlotService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SlotController.class)
@Import(GlobalExceptionHandler.class)
class SlotControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SlotService slotService;

    @Test
    void postSlot_shouldReturn201WithLocationHeader() throws Exception {
        when(slotService.create(any()))
                .thenReturn(new SlotResponseDto(1L, "2026-06-15_09:00", "SALLE-A1", true));

        String payload = """
                {
                  "slotCode": "2026-06-15_09:00",
                  "roomCode": "SALLE-A1",
                  "available": true
                }
                """;

        mockMvc.perform(post("/api/v1/slots")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/v1/slots/1")))
                .andExpect(jsonPath("$.slotCode").value("2026-06-15_09:00"))
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void postSlot_withInvalidSlotFormat_shouldReturn400ProblemDetail() throws Exception {
        String invalidPayload = """
                {
                  "slotCode": "15-06-2026 09h",
                  "roomCode": "SALLE-A1"
                }
                """;

        mockMvc.perform(post("/api/v1/slots")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"))
                .andExpect(jsonPath("$.errors.slotCode").exists());
    }

    @Test
    void getSlots_shouldReturn200List() throws Exception {
        when(slotService.findAll())
                .thenReturn(List.of(new SlotResponseDto(1L, "2026-06-15_09:00", "SALLE-A1", true)));

        mockMvc.perform(get("/api/v1/slots"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].roomCode").value("SALLE-A1"));
    }

    @Test
    void deleteSlot_whenExistsAndFree_shouldReturn204() throws Exception {
        doNothing().when(slotService).delete(1L);

        mockMvc.perform(delete("/api/v1/slots/1"))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteSlot_whenMissing_shouldReturn404() throws Exception {
        doThrow(new ResourceNotFoundException("Créneau introuvable avec l'id 99")).when(slotService).delete(99L);

        mockMvc.perform(delete("/api/v1/slots/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void deleteSlot_whenAssigned_shouldReturn422() throws Exception {
        doThrow(new BusinessRuleException("Créneau affecté")).when(slotService).delete(2L);

        mockMvc.perform(delete("/api/v1/slots/2"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void postSlotBatch_whenValid_shouldReturn201() throws Exception {
        SlotBatchResponseDto response = new SlotBatchResponseDto(
                2, 2, 0,
                List.of(
                        new SlotResponseDto(1L, "2026-12-08_09:00", "SALLE-A1", true),
                        new SlotResponseDto(2L, "2026-12-08_10:00", "SALLE-A1", true)
                )
        );
        when(slotService.createBatch(any())).thenReturn(response);

        String payload = """
                {
                  "dates": ["2026-12-08"],
                  "times": ["09:00", "10:00"],
                  "rooms": ["SALLE-A1"]
                }
                """;

        mockMvc.perform(post("/api/v1/slots/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requested").value(2))
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.skipped").value(0));
    }

    @Test
    void postSlotBatch_whenImpossibleDate_shouldReturn400() throws Exception {
        String payload = """
                {
                  "dates": ["2026-13-40"],
                  "times": ["09:00"],
                  "rooms": ["SALLE-A1"]
                }
                """;

        mockMvc.perform(post("/api/v1/slots/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    void postSlotBatch_whenEmptyList_shouldReturn400() throws Exception {
        String payload = """
                {
                  "dates": [],
                  "times": ["09:00"],
                  "rooms": ["SALLE-A1"]
                }
                """;

        mockMvc.perform(post("/api/v1/slots/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"));
    }

    @Test
    void postSlotBatch_whenExceedingTotalLimit_shouldReturn400() throws Exception {
        String payload = """
                {
                  "dates": ["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05",
                            "2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10"],
                  "times": ["08:00", "09:00", "10:00", "11:00", "12:00", "13:00", "14:00", "15:00", "16:00", "17:00"],
                  "rooms": ["SALLE-A1", "SALLE-A2", "SALLE-A3", "SALLE-A4", "SALLE-A5", "SALLE-A6"]
                }
                """;

        mockMvc.perform(post("/api/v1/slots/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"));
    }
}