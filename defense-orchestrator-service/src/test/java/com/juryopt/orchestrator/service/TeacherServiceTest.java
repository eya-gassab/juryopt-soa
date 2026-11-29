package com.juryopt.orchestrator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.domain.Teacher;
import com.juryopt.orchestrator.domain.TeacherUnavailability;
import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import com.juryopt.orchestrator.exception.DuplicateResourceException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.TeacherRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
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
}