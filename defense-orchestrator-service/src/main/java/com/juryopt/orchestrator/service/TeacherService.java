package com.juryopt.orchestrator.service;

import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.Teacher;
import com.juryopt.orchestrator.domain.TeacherUnavailability;
import com.juryopt.orchestrator.dto.TeacherRequestDto;
import com.juryopt.orchestrator.dto.TeacherResponseDto;
import com.juryopt.orchestrator.dto.UnavailabilityRequestDto;
import com.juryopt.orchestrator.dto.UnavailabilityResponseDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.DuplicateResourceException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.TeacherRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TeacherService {

    private final TeacherRepository teacherRepository;
    private final TeacherUnavailabilityRepository unavailabilityRepository;
    private final DefenseRequestRepository defenseRepository;

    public TeacherService(
            TeacherRepository teacherRepository,
            TeacherUnavailabilityRepository unavailabilityRepository,
            DefenseRequestRepository defenseRepository
    ) {
        this.teacherRepository = teacherRepository;
        this.unavailabilityRepository = unavailabilityRepository;
        this.defenseRepository = defenseRepository;
    }

    @Transactional
    public TeacherResponseDto createTeacher(TeacherRequestDto request) {
        String code = request.code().trim();
        if (teacherRepository.existsByCode(code)) {
            throw new DuplicateResourceException("L'enseignant avec le code " + code + " existe déjà.");
        }

        String normalizedEmail = normalizeEmail(request.email());
        Teacher saved = teacherRepository.save(
                new Teacher(code, request.fullName().trim(), normalizedEmail)
        );
        return TeacherResponseDto.from(saved);
    }

    public List<TeacherResponseDto> findAllTeachers() {
        return teacherRepository.findAllByOrderByCodeAsc()
                .stream()
                .map(TeacherResponseDto::from)
                .toList();
    }

    public TeacherResponseDto findTeacherByCode(String code) {
        Teacher teacher = teacherRepository.findByCode(code)
                .orElseThrow(() -> new ResourceNotFoundException("Enseignant introuvable avec le code " + code + "."));
        return TeacherResponseDto.from(teacher);
    }

    @Transactional
    public UnavailabilityResponseDto addUnavailability(String teacherCode, UnavailabilityRequestDto request) {
        assertTeacherExists(teacherCode);

        String slotCode = request.slotCode().trim();
        if (unavailabilityRepository.existsByTeacherCodeAndSlotCode(teacherCode, slotCode)) {
            throw new DuplicateResourceException(
                    "L'indisponibilité pour l'enseignant " + teacherCode + " sur le créneau " + slotCode + " est déjà déclarée."
            );
        }

        assertNotInPublishedDefense(teacherCode, slotCode);

        TeacherUnavailability saved = unavailabilityRepository.save(
                new TeacherUnavailability(teacherCode, slotCode)
        );
        return UnavailabilityResponseDto.from(saved);
    }

    public List<UnavailabilityResponseDto> findUnavailabilitiesByTeacherCode(String teacherCode) {
        assertTeacherExists(teacherCode);

        return unavailabilityRepository.findByTeacherCodeOrderBySlotCodeAsc(teacherCode)
                .stream()
                .map(UnavailabilityResponseDto::from)
                .toList();
    }

    @Transactional
    public void deleteUnavailability(String teacherCode, Long unavailabilityId) {
        assertTeacherExists(teacherCode);

        TeacherUnavailability unavailability = unavailabilityRepository
                .findByIdAndTeacherCode(unavailabilityId, teacherCode)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Indisponibilité " + unavailabilityId + " introuvable pour l'enseignant " + teacherCode + "."
                ));

        unavailabilityRepository.delete(unavailability);
    }

    private void assertTeacherExists(String teacherCode) {
        if (!teacherRepository.existsByCode(teacherCode)) {
            throw new ResourceNotFoundException("Enseignant introuvable avec le code " + teacherCode + ".");
        }
    }

    private void assertNotInPublishedDefense(String teacherCode, String slotCode) {
        List<DefenseRequest> publishedOnSlot = defenseRepository
                .findByStatusAndAssignedSlotCode(DefenseStatus.PUBLISHED, slotCode);

        for (DefenseRequest defense : publishedOnSlot) {
            if (isInJury(defense, teacherCode)) {
                throw new BusinessRuleException(
                        "Impossible de déclarer l'enseignant " + teacherCode + " indisponible sur le créneau "
                                + slotCode + " : il siège déjà dans la soutenance publiée de "
                                + defense.getStudentMatricule() + "."
                );
            }
        }
    }

    private boolean isInJury(DefenseRequest defense, String teacherCode) {
        return teacherCode.equals(defense.getSupervisorCode())
                || teacherCode.equals(defense.getPresidentCode())
                || teacherCode.equals(defense.getRapporteurCode());
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}