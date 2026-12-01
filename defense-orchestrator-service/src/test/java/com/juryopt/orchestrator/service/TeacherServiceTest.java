package com.juryopt.orchestrator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.TeacherUnavailability;
import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.DuplicateResourceException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.TeacherRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TeacherServiceTest {

    @Mock
    private TeacherRepository teacherRepository;

    @Mock
    private TeacherUnavailabilityRepository unavailabilityRepository;

    @Mock
    private DefenseRequestRepository defenseRepository;

    @InjectMocks
    private TeacherService teacherService;

    @Test
    void createTeacher_throwsDuplicateResourceException_whenCodeExists() {
        when(teacherRepository.existsByCode("PROF-01")).thenReturn(true);
        TeacherRequestDto request = new TeacherRequestDto("PROF-01", "Sami Trabelsi", null);

        assertThrows(DuplicateResourceException.class, () -> teacherService.createTeacher(request));
    }

    @Test
    void addUnavailability_throwsResourceNotFoundException_whenTeacherDoesNotExist() {
        when(teacherRepository.existsByCode("PROF-99")).thenReturn(false);
        UnavailabilityRequestDto request = new UnavailabilityRequestDto("2026-12-08_09:00");

        assertThrows(ResourceNotFoundException.class, () -> teacherService.addUnavailability("PROF-99", request));
    }

    @Test
    void addUnavailability_throwsDuplicateResourceException_whenSlotAlreadyDeclared() {
        when(teacherRepository.existsByCode("PROF-01")).thenReturn(true);
        when(unavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-01", "2026-12-08_09:00"))
                .thenReturn(true);
        UnavailabilityRequestDto request = new UnavailabilityRequestDto("2026-12-08_09:00");

        assertThrows(DuplicateResourceException.class, () -> teacherService.addUnavailability("PROF-01", request));
    }

    @Test
    void deleteUnavailability_throwsResourceNotFoundException_whenBelongsToAnotherTeacher() {
        when(teacherRepository.existsByCode("PROF-02")).thenReturn(true);
        when(unavailabilityRepository.findByIdAndTeacherCode(10L, "PROF-02")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> teacherService.deleteUnavailability("PROF-02", 10L));
    }

    @Test
    void createAndDeleteUnavailability_succeedsForOwnerTeacher() {
        when(teacherRepository.existsByCode("PROF-01")).thenReturn(true);
        when(unavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-01", "2026-12-08_11:00"))
                .thenReturn(false);
        when(unavailabilityRepository.save(any(TeacherUnavailability.class)))
                .thenReturn(new TeacherUnavailability("PROF-01", "2026-12-08_11:00"));

        var created = teacherService.addUnavailability("PROF-01", new UnavailabilityRequestDto("2026-12-08_11:00"));
        assertEquals("PROF-01", created.teacherCode());
        assertEquals("2026-12-08_11:00", created.slotCode());

        TeacherUnavailability existing = new TeacherUnavailability("PROF-01", "2026-12-08_11:00");
        when(unavailabilityRepository.findByIdAndTeacherCode(1L, "PROF-01")).thenReturn(Optional.of(existing));

        teacherService.deleteUnavailability("PROF-01", 1L);
        verify(unavailabilityRepository).delete(existing);
    }

    // ---------- Nouveaux tests protection soutenances publiées ----------

    @Test
    void addUnavailability_throwsBusinessRuleException_whenTeacherIsSupervisorInPublishedDefense() {
        DefenseRequest published = publishedDefense("ETU-2026-001", "2026-12-08_09:00", "PROF-01", "PROF-02", "PROF-03");
        when(teacherRepository.existsByCode("PROF-01")).thenReturn(true);
        when(unavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-01", "2026-12-08_09:00"))
                .thenReturn(false);
        when(defenseRepository.findByStatusAndAssignedSlotCode(DefenseStatus.PUBLISHED, "2026-12-08_09:00"))
                .thenReturn(List.of(published));

        BusinessRuleException ex = assertThrows(
                BusinessRuleException.class,
                () -> teacherService.addUnavailability("PROF-01", new UnavailabilityRequestDto("2026-12-08_09:00"))
        );

        assertTrue(ex.getMessage().contains("ETU-2026-001"));
        verify(unavailabilityRepository, never()).save(any());
    }

    @Test
    void addUnavailability_throwsBusinessRuleException_whenTeacherIsPresidentInPublishedDefense() {
        DefenseRequest published = publishedDefense("ETU-2026-002", "2026-12-08_10:00", "PROF-01", "PROF-02", "PROF-03");
        when(teacherRepository.existsByCode("PROF-02")).thenReturn(true);
        when(unavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-02", "2026-12-08_10:00"))
                .thenReturn(false);
        when(defenseRepository.findByStatusAndAssignedSlotCode(DefenseStatus.PUBLISHED, "2026-12-08_10:00"))
                .thenReturn(List.of(published));

        BusinessRuleException ex = assertThrows(
                BusinessRuleException.class,
                () -> teacherService.addUnavailability("PROF-02", new UnavailabilityRequestDto("2026-12-08_10:00"))
        );

        assertTrue(ex.getMessage().contains("ETU-2026-002"));
        verify(unavailabilityRepository, never()).save(any());
    }

    @Test
    void addUnavailability_throwsBusinessRuleException_whenTeacherIsRapporteurInPublishedDefense() {
        DefenseRequest published = publishedDefense("ETU-2026-003", "2026-12-08_11:00", "PROF-01", "PROF-02", "PROF-03");
        when(teacherRepository.existsByCode("PROF-03")).thenReturn(true);
        when(unavailabilityRepository.existsByTeacherCodeAndSlotCode("PROF-03", "2026-12-08_11:00"))
                .thenReturn(false);
        when(defenseRepository.findByStatusAndAssignedSlotCode(DefenseStatus.PUBLISHED, "2026-12-08_11:00"))
                .thenReturn(List.of(published));

        BusinessRuleException ex = assertThrows(
                BusinessRuleException.class,
                () -> teacherService.addUnavailability("PROF-03", new UnavailabilityRequestDto("2026-12-08_11:00"))
        );

        assertTrue(ex.getMessage().contains("ETU-2026-003"));
        verify(unavailabilityRepository, never()).save(any());
    }

    private DefenseRequest publishedDefense(String matricule, String slotCode,
                                            String sup, String pres, String rap) {
        DefenseRequest defense = new DefenseRequest(
                matricule, "Étudiant Publié", "Sujet PFE", sup, pres, rap, DefenseStatus.PUBLISHED
        );
        defense.setAssignedSlotCode(slotCode);
        defense.setAssignedRoomCode("SALLE-A1");
        return defense;
    }
}