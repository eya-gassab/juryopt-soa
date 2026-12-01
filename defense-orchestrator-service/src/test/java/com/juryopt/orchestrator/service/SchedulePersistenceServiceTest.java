package com.juryopt.orchestrator.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseSchedule;
import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import com.juryopt.orchestrator.dto.ProposedAssignmentDto;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.DefenseScheduleRepository;
import com.juryopt.orchestrator.repository.DefenseSlotRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class SchedulePersistenceServiceTest {

    @Mock
    private DefenseRequestRepository defenseRepository;

    @Mock
    private DefenseScheduleRepository scheduleRepository;

    @Mock
    private DefenseSlotRepository slotRepository;

    @InjectMocks
    private SchedulePersistenceService persistenceService;

    @Test
    void markDefensePublishedAndReserveSlot_shouldPublishDefenseAndMarkSlotUnavailable() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", "PROF-02", "PROF-03", DefenseStatus.SCHEDULED
        );
        defense.setAssignedSlotCode("2026-06-15_09:00");
        defense.setAssignedRoomCode("SALLE-A1");

        DefenseSlot slot = new DefenseSlot("2026-06-15_09:00", "SALLE-A1", true);

        when(defenseRepository.save(any(DefenseRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-06-15_09:00", "SALLE-A1"))
                .thenReturn(Optional.of(slot));

        DefenseRequest result = persistenceService.markDefensePublishedAndReserveSlot(defense, "REG-2026-0001");

        assertThat(result.getStatus()).isEqualTo(DefenseStatus.PUBLISHED);
        assertThat(result.getRegistryCode()).isEqualTo("REG-2026-0001");
        assertThat(slot.isAvailable()).isFalse();
        verify(defenseRepository).save(defense);
        verify(slotRepository).save(slot);
    }

    @Test
    void markDefensePublishedAndReserveSlot_whenSlotAlreadyUnavailable_shouldNotSaveSlotAgain() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", "PROF-02", "PROF-03", DefenseStatus.SCHEDULED
        );
        defense.setAssignedSlotCode("2026-06-15_09:00");
        defense.setAssignedRoomCode("SALLE-A1");

        DefenseSlot slot = new DefenseSlot("2026-06-15_09:00", "SALLE-A1", false);

        when(defenseRepository.save(any(DefenseRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slotRepository.findBySlotCodeAndRoomCode("2026-06-15_09:00", "SALLE-A1"))
                .thenReturn(Optional.of(slot));

        DefenseRequest result = persistenceService.markDefensePublishedAndReserveSlot(defense, "REG-2026-0001");

        assertThat(result.getStatus()).isEqualTo(DefenseStatus.PUBLISHED);
        assertThat(slot.isAvailable()).isFalse();
        verify(slotRepository, never()).save(any());
    }

    // ---------- Nouveaux tests O5 ----------

    @Test
    void saveOptimizationResult_whenRolesWereNull_shouldPersistComposedCodesAndMarkComposed() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", null, null, DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(defense, "id", 1L);

        ProposedAssignmentDto assignment = new ProposedAssignmentDto(
                "1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"
        );
        when(scheduleRepository.save(any(DefenseSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        persistenceService.saveOptimizationResult(
                List.of(defense), List.of(assignment), ScheduleStatus.DRAFT, 1, 0, 0.0
        );

        assertThat(defense.getPresidentCode()).isEqualTo("PROF-02");
        assertThat(defense.getRapporteurCode()).isEqualTo("PROF-03");
        assertThat(defense.isPresidentComposed()).isTrue();
        assertThat(defense.isRapporteurComposed()).isTrue();
        assertThat(defense.getStatus()).isEqualTo(DefenseStatus.SCHEDULED);
    }

    @Test
    void saveOptimizationResult_whenRolesWereEnteredManually_shouldNeverOverwriteManualCodes() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", "PROF-02", "PROF-03", DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(defense, "id", 1L);

        ProposedAssignmentDto assignment = new ProposedAssignmentDto(
                "1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", "PROF-08", "PROF-09"
        );
        when(scheduleRepository.save(any(DefenseSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        persistenceService.saveOptimizationResult(
                List.of(defense), List.of(assignment), ScheduleStatus.DRAFT, 1, 0, 0.0
        );

        assertThat(defense.getPresidentCode()).isEqualTo("PROF-02");
        assertThat(defense.getRapporteurCode()).isEqualTo("PROF-03");
        assertThat(defense.isPresidentComposed()).isFalse();
        assertThat(defense.isRapporteurComposed()).isFalse();
    }

    @Test
    void saveOptimizationResult_whenRolesWerePreviouslyComposed_shouldAllowRecompositionUpdate() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", "PROF-02", "PROF-03", DefenseStatus.SCHEDULED
        );
        defense.setPresidentComposed(true);
        defense.setRapporteurComposed(false);
        ReflectionTestUtils.setField(defense, "id", 1L);

        ProposedAssignmentDto assignment = new ProposedAssignmentDto(
                "1", "2026-12-08_10:00", "SALLE-A2", "PROF-01", "PROF-07", "PROF-09"
        );
        when(scheduleRepository.save(any(DefenseSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        persistenceService.saveOptimizationResult(
                List.of(defense), List.of(assignment), ScheduleStatus.DRAFT, 1, 0, 0.0
        );

        assertThat(defense.getPresidentCode()).isEqualTo("PROF-07");
        assertThat(defense.isPresidentComposed()).isTrue();
        assertThat(defense.getRapporteurCode()).isEqualTo("PROF-03");
        assertThat(defense.isRapporteurComposed()).isFalse();
    }

    @Test
    void saveOptimizationResult_whenFallbackReturnsEmptyRoles_shouldKeepNullAndNotMarkComposed() {
        DefenseRequest defense = new DefenseRequest(
                "ETU-2026-001", "Amine Ben Salem", "Sujet PFE",
                "PROF-01", null, null, DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(defense, "id", 1L);

        ProposedAssignmentDto fallbackAssignment = new ProposedAssignmentDto(
                "1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", "", null
        );
        when(scheduleRepository.save(any(DefenseSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        persistenceService.saveOptimizationResult(
                List.of(defense), List.of(fallbackAssignment), ScheduleStatus.UNOPTIMIZED_FALLBACK, 1, 0, 0.0
        );

        assertThat(defense.getPresidentCode()).isNull();
        assertThat(defense.getRapporteurCode()).isNull();
        assertThat(defense.isPresidentComposed()).isFalse();
        assertThat(defense.isRapporteurComposed()).isFalse();
    }
}