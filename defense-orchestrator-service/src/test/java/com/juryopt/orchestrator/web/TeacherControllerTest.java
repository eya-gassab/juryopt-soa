package com.juryopt.orchestrator.web;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.TeacherResponseDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityResponseDto;
import com.juryopt.orchestrator.exception.DuplicateResourceException;
import com.juryopt.orchestrator.exception.GlobalExceptionHandler;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.service.TeacherService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TeacherController.class)
@Import(GlobalExceptionHandler.class)
class TeacherControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TeacherService teacherService;

    @Test
    void createTeacher_returns201AndLocationHeader() throws Exception {
        TeacherRequestDto req = new TeacherRequestDto("PROF-01", "Sami Trabelsi", "sami.trabelsi@fsm-demo.example");
        TeacherResponseDto res = new TeacherResponseDto(1L, "PROF-01", "Sami Trabelsi", "sami.trabelsi@fsm-demo.example");
        when(teacherService.createTeacher(any(TeacherRequestDto.class))).thenReturn(res);

        mockMvc.perform(post("/api/v1/teachers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/teachers/PROF-01"))
                .andExpect(jsonPath("$.code").value("PROF-01"))
                .andExpect(jsonPath("$.fullName").value("Sami Trabelsi"));
    }

    @Test
    void createTeacher_withInvalidCode_returns400() throws Exception {
        TeacherRequestDto req = new TeacherRequestDto("ENS-01", "Sami Trabelsi", null);

        mockMvc.perform(post("/api/v1/teachers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createTeacher_whenDuplicate_returns409() throws Exception {
        TeacherRequestDto req = new TeacherRequestDto("PROF-01", "Sami Trabelsi", null);
        when(teacherService.createTeacher(any(TeacherRequestDto.class)))
                .thenThrow(new DuplicateResourceException("L'enseignant avec le code PROF-01 existe déjà."));

        mockMvc.perform(post("/api/v1/teachers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict());
    }

    @Test
    void getTeacherByCode_whenMissing_returns404() throws Exception {
        when(teacherService.findTeacherByCode("PROF-99"))
                .thenThrow(new ResourceNotFoundException("Enseignant introuvable avec le code PROF-99."));

        mockMvc.perform(get("/api/v1/teachers/PROF-99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getAllTeachers_returns200() throws Exception {
        when(teacherService.findAllTeachers()).thenReturn(List.of(
                new TeacherResponseDto(1L, "PROF-01", "Sami Trabelsi", null)
        ));

        mockMvc.perform(get("/api/v1/teachers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("PROF-01"));
    }

    @Test
    void addUnavailability_returns201AndLocationHeader() throws Exception {
        UnavailabilityRequestDto req = new UnavailabilityRequestDto("2026-12-08_09:00");
        UnavailabilityResponseDto res = new UnavailabilityResponseDto(5L, "PROF-01", "2026-12-08_09:00");
        when(teacherService.addUnavailability(eq("PROF-01"), any(UnavailabilityRequestDto.class))).thenReturn(res);

        mockMvc.perform(post("/api/v1/teachers/PROF-01/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/teachers/PROF-01/unavailabilities/5"))
                .andExpect(jsonPath("$.slotCode").value("2026-12-08_09:00"));
    }

    @Test
    void addUnavailability_withInvalidSlotFormat_returns400() throws Exception {
        UnavailabilityRequestDto req = new UnavailabilityRequestDto("08-12-2026 9h");

        mockMvc.perform(post("/api/v1/teachers/PROF-01/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addUnavailability_forUnknownTeacher_returns404() throws Exception {
        UnavailabilityRequestDto req = new UnavailabilityRequestDto("2026-12-08_09:00");
        when(teacherService.addUnavailability(eq("PROF-99"), any(UnavailabilityRequestDto.class)))
                .thenThrow(new ResourceNotFoundException("Enseignant introuvable avec le code PROF-99."));

        mockMvc.perform(post("/api/v1/teachers/PROF-99/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isNotFound());
    }

    @Test
    void addUnavailability_whenDuplicate_returns409() throws Exception {
        UnavailabilityRequestDto req = new UnavailabilityRequestDto("2026-12-08_09:00");
        when(teacherService.addUnavailability(eq("PROF-01"), any(UnavailabilityRequestDto.class)))
                .thenThrow(new DuplicateResourceException("Déjà déclarée."));

        mockMvc.perform(post("/api/v1/teachers/PROF-01/unavailabilities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict());
    }

    @Test
    void getUnavailabilities_whenTeacherMissing_returns404() throws Exception {
        when(teacherService.findUnavailabilitiesByTeacherCode("PROF-99"))
                .thenThrow(new ResourceNotFoundException("Enseignant introuvable avec le code PROF-99."));

        mockMvc.perform(get("/api/v1/teachers/PROF-99/unavailabilities"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteUnavailability_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/teachers/PROF-01/unavailabilities/5"))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteUnavailability_whenNotFoundOrWrongTeacher_returns404() throws Exception {
        doThrow(new ResourceNotFoundException("Indisponibilité 5 introuvable pour l'enseignant PROF-02."))
                .when(teacherService).deleteUnavailability("PROF-02", 5L);

        mockMvc.perform(delete("/api/v1/teachers/PROF-02/unavailabilities/5"))
                .andExpect(status().isNotFound());
    }

    // ---------- Nouveau test O5 ----------

    @Test
    void deleteUnavailability_withNonNumericId_returns400ProblemDetail() throws Exception {
        mockMvc.perform(delete("/api/v1/teachers/PROF-01/unavailabilities/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Invalid Parameter"))
                .andExpect(jsonPath("$.detail", containsString("abc")));
    }
}