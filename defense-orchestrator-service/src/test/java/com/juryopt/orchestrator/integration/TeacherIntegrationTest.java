package com.juryopt.orchestrator.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TeacherIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullTeacherAndUnavailabilityLifecycle_onH2() throws Exception {
        TeacherRequestDto teacherRequest = new TeacherRequestDto(
                "PROF-01",
                "Amira Ben Ali",
                "amira.benali@fsm-demo.example"
        );

        mockMvc.perform(post("/api/v1/teachers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(teacherRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("PROF-01"));

        UnavailabilityRequestDto unavRequest = new UnavailabilityRequestDto("2026-12-08_09:00");

        MvcResult createdResult = mockMvc.perform(post("/api/v1/teachers/PROF-01/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unavRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slotCode").value("2026-12-08_09:00"))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createdResult.getResponse().getContentAsString());
        long unavailabilityId = createdJson.get("id").asLong();

        mockMvc.perform(post("/api/v1/teachers/PROF-01/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unavRequest)))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/teachers/PROF-01/unavailabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(delete("/api/v1/teachers/PROF-01/unavailabilities/{id}", unavailabilityId))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/v1/teachers/PROF-01/unavailabilities/{id}", unavailabilityId))
                .andExpect(status().isNotFound());
    }
}