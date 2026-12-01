package com.juryopt.orchestrator.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.client.OptimizerGrpcClient;
import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseSchedule;
import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import com.juryopt.orchestrator.dto.AssignmentRequestDto;
import com.juryopt.orchestrator.dto.AssignmentResponseDto;
import com.juryopt.orchestrator.dto.ConflictDto;
import com.juryopt.orchestrator.exception.AssignmentConflictException;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.ExternalServiceUnavailableException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.DefenseScheduleRepository;
import com.juryopt.orchestrator.repository.DefenseSlotRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AssignmentServiceTest {

    @Mock
    private DefenseRequestRepository defenseRepository;

    @Mock
    private DefenseSlotRepository slotRepository;

    @Mock
    private DefenseScheduleRepository scheduleRepository;

    @Mock
    private TeacherUnavailabilityRepository teacherUnavailabilityRepository;

    @Mock
    private OptimizerGrpcClient optimizerGrpcClient;

    @InjectMocks
    private AssignmentService assignmentService;

    @Test
    void assign_whenDefenseUnknown_shouldThrow404() {
        when(defenseRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> assignmentService.assign(99L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void assign_whenDefensePublished_shouldThrow422() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.PUBLISHED);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void assign_whenDefenseProvisional_shouldThrow422() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.PROVISIONAL_PENDING_CLEARANCE);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void assign_whenSlotUnknown_shouldThrow404() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void assign_whenSlotUnavailable_shouldThrow422() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", false);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.of(slot));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void assign_whenTeacherUnavailable_shouldThrow422AndMentionTeacher() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.of(slot));
        when(teacherUnavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-01", "2026-12-08_09:00")).thenReturn(false);
        when(teacherUnavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-02", "2026-12-08_09:00")).thenReturn(true);

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("PROF-02");
    }

    @Test
    void assign_whenConflictConcernsTargetDefense_shouldThrow422AndNeverSave() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        ConflictDto conflict = new ConflictDto("ROOM_DOUBLE_BOOKING", "2026-12-08_09:00", "SALLE-A1", List.of("1", "2"));

        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.of(slot));
        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED)))
                .thenReturn(List.of(d));
        when(optimizerGrpcClient.evaluateSchedule(any())).thenReturn(List.of(conflict));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(AssignmentConflictException.class);

        verify(defenseRepository, never()).save(any());
        verify(scheduleRepository, never()).save(any());
    }

    @Test
    void assign_whenValidMove_shouldUpdateStatusScheduledAndSlot() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);

        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.of(slot));
        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED)))
                .thenReturn(List.of(d));
        when(optimizerGrpcClient.evaluateSchedule(any())).thenReturn(List.of());
        when(defenseRepository.save(any(DefenseRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.empty());

        AssignmentResponseDto response = assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1"));

        assertThat(response.defense().status()).isEqualTo(DefenseStatus.SCHEDULED);
        assertThat(response.defense().assignedSlotCode()).isEqualTo("2026-12-08_09:00");
        assertThat(response.defense().assignedRoomCode()).isEqualTo("SALLE-A1");
        assertThat(response.remainingConflicts()).isEmpty();
        verify(defenseRepository).save(d);
    }

    @Test
    void assign_whenUnrelatedPreexistingConflictExists_shouldReturn200AndUpdateDraftConflictCount() {
        DefenseRequest d1 = buildDefense(1L, DefenseStatus.SCHEDULED);
        d1.setAssignedSlotCode("2026-12-08_09:00");
        d1.setAssignedRoomCode("SALLE-A1");

        DefenseSlot newSlot = new DefenseSlot("2026-12-08_11:00", "SALLE-A2", true);
        ConflictDto unrelatedConflict = new ConflictDto(
                "TEACHER_DOUBLE_BOOKING", "2026-12-08_10:00", "PROF-09", List.of("3", "4")
        );
        DefenseSchedule draft = new DefenseSchedule(LocalDateTime.now(), ScheduleStatus.DRAFT, 4, 2, 0.5);
        ReflectionTestUtils.setField(draft, "id", 7L);

        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d1));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_11:00", "SALLE-A2")).thenReturn(Optional.of(newSlot));
        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED)))
                .thenReturn(List.of(d1));
        when(optimizerGrpcClient.evaluateSchedule(any())).thenReturn(List.of(unrelatedConflict));
        when(defenseRepository.save(any(DefenseRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(draft));
        when(scheduleRepository.save(any(DefenseSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        AssignmentResponseDto response = assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_11:00", "SALLE-A2"));

        assertThat(response.defense().status()).isEqualTo(DefenseStatus.SCHEDULED);
        assertThat(response.remainingConflicts()).hasSize(1);
        assertThat(draft.getConflictCount()).isEqualTo(1);
        verify(scheduleRepository).save(draft);
    }

    @Test
    void assign_whenOptimizerUnavailable_shouldPropagateExternalServiceUnavailableException() {
        DefenseRequest d = buildDefense(1L, DefenseStatus.ELIGIBLE);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);

        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(Optional.of(slot));
        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED)))
                .thenReturn(List.of(d));
        when(optimizerGrpcClient.evaluateSchedule(any()))
                .thenThrow(new ExternalServiceUnavailableException("gRPC indisponible"));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        verify(defenseRepository, never()).save(any());
    }

    // ---------- Nouveaux tests O5 ----------

    @Test
    void assign_whenPresidentIsNull_shouldThrowBusinessRuleExceptionWithoutNpe() {
        DefenseRequest d = new DefenseRequest(
                "ETU-2026-001", "Étudiant 1", "Projet PFE",
                "PROF-01", null, "PROF-03", DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(d, "id", 1L);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("jury est incomplet");

        verifyNoInteractions(slotRepository, teacherUnavailabilityRepository, optimizerGrpcClient);
    }

    @Test
    void assign_whenRapporteurIsNull_shouldThrowBusinessRuleExceptionWithoutNpe() {
        DefenseRequest d = new DefenseRequest(
                "ETU-2026-001", "Étudiant 1", "Projet PFE",
                "PROF-01", "PROF-02", null, DefenseStatus.SCHEDULED
        );
        ReflectionTestUtils.setField(d, "id", 1L);
        when(defenseRepository.findById(1L)).thenReturn(Optional.of(d));

        assertThatThrownBy(() -> assignmentService.assign(1L, new AssignmentRequestDto("2026-12-08_09:00", "SALLE-A1")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("jury est incomplet");

        verifyNoInteractions(slotRepository, teacherUnavailabilityRepository, optimizerGrpcClient);
    }

    private DefenseRequest buildDefense(Long id, DefenseStatus status) {
        DefenseRequest d = new DefenseRequest(
                "ETU-2026-00" + id, "Étudiant " + id, "Projet PFE",
                "PROF-01", "PROF-02", "PROF-03", status
        );
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }
}