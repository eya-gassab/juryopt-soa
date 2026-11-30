package com.juryopt.orchestrator.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.dto.DefenseResponseDto;
import com.juryopt.orchestrator.exception.GlobalExceptionHandler;
import com.juryopt.orchestrator.service.DefenseService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DefenseController.class)
@Import(GlobalExceptionHandler.class)
class DefenseControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private DefenseService defenseService;

    @Test
    void getDefenses_withoutMatricule_shouldCallFindAll() throws Exception {
        DefenseResponseDto dto = new DefenseResponseDto(
                1L, "ETU-2026-001", "Alice", "Sujet IA",
                "PROF-01", "PROF-02", "PROF-03",
                DefenseStatus.ELIGIBLE, "CLR-1", null, null, null
        );
        when(defenseService.findAll()).thenReturn(List.of(dto));

        mockMvc.perform(get("/api/v1/defenses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentMatricule").value("ETU-2026-001"));

        verify(defenseService).findAll();
    }

    @Test
    void getDefenses_withMatriculeFound_shouldReturnSingleElementList() throws Exception {
        DefenseResponseDto dto = new DefenseResponseDto(
                1L, "ETU-2026-001", "Alice", "Sujet IA",
                "PROF-01", "PROF-02", "PROF-03",
                DefenseStatus.ELIGIBLE, "CLR-1", null, null, null
        );
        when(defenseService.findByMatricule("ETU-2026-001")).thenReturn(List.of(dto));

        mockMvc.perform(get("/api/v1/defenses").param("matricule", "ETU-2026-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentMatricule").value("ETU-2026-001"));

        verify(defenseService).findByMatricule("ETU-2026-001");
    }

    @Test
    void getDefenses_withMatriculeNotFound_shouldReturnEmptyList() throws Exception {
        when(defenseService.findByMatricule("ETU-INCONNU")).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/defenses").param("matricule", "ETU-INCONNU"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        verify(defenseService).findByMatricule("ETU-INCONNU");
    }
}