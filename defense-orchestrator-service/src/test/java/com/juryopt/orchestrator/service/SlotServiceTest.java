package com.juryopt.orchestrator.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.dto.SlotBatchRequestDto;
import com.juryopt.orchestrator.dto.SlotBatchResponseDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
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
class SlotServiceTest {

    @Mock
    private DefenseSlotRepository slotRepository;

    @Mock
    private DefenseRequestRepository defenseRepository;

    @InjectMocks
    private SlotService slotService;

    @Test
    void createBatch_shouldSkipExistingDuplicatesAndReturnAccurateCounts() {
        when(slotRepository.existsBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A1")).thenReturn(true);
        when(slotRepository.existsBySlotCodeAndRoomCode("2026-12-08_09:00", "SALLE-A2")).thenReturn(false);
        when(slotRepository.existsBySlotCodeAndRoomCode("2026-12-08_10:00", "SALLE-A1")).thenReturn(false);
        when(slotRepository.existsBySlotCodeAndRoomCode("2026-12-08_10:00", "SALLE-A2")).thenReturn(false);

        when(slotRepository.save(any(DefenseSlot.class))).thenAnswer(inv -> {
            DefenseSlot s = inv.getArgument(0);
            ReflectionTestUtils.setField(s, "id", 10L);
            return s;
        });

        SlotBatchRequestDto request = new SlotBatchRequestDto(
                List.of("2026-12-08"),
                List.of("09:00", "10:00"),
                List.of("SALLE-A1", "SALLE-A2")
        );

        SlotBatchResponseDto response = slotService.createBatch(request);

        assertThat(response.requested()).isEqualTo(4);
        assertThat(response.created()).isEqualTo(3);
        assertThat(response.skipped()).isEqualTo(1);
        assertThat(response.slots()).hasSize(3);
        verify(slotRepository, times(3)).save(any(DefenseSlot.class));
    }

    @Test
    void delete_whenSlotNotFound_shouldThrow404() {
        when(slotRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> slotService.delete(42L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_whenAssignedToScheduledOrPublishedDefense_shouldThrow422() {
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        ReflectionTestUtils.setField(slot, "id", 5L);

        when(slotRepository.findById(5L)).thenReturn(Optional.of(slot));
        when(defenseRepository.existsByAssignedSlotCodeAndAssignedRoomCodeAndStatusIn(
                eq("2026-12-08_09:00"),
                eq("SALLE-A1"),
                eq(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED))
        )).thenReturn(true);

        assertThatThrownBy(() -> slotService.delete(5L))
                .isInstanceOf(BusinessRuleException.class);

        verify(slotRepository, never()).delete(any());
    }

    @Test
    void delete_whenUnassigned_shouldDeleteSlot() {
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        ReflectionTestUtils.setField(slot, "id", 6L);

        when(slotRepository.findById(6L)).thenReturn(Optional.of(slot));
        when(defenseRepository.existsByAssignedSlotCodeAndAssignedRoomCodeAndStatusIn(
                eq("2026-12-08_09:00"),
                eq("SALLE-A1"),
                eq(List.of(DefenseStatus.SCHEDULED, DefenseStatus.PUBLISHED))
        )).thenReturn(false);

        slotService.delete(6L);

        verify(slotRepository).delete(slot);
    }
}