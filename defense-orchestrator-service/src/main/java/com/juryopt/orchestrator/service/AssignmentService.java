package com.juryopt.orchestrator.service;

import com.juryopt.orchestrator.client.OptimizerGrpcClient;
import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseSchedule;
import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import com.juryopt.orchestrator.dto.AssignmentRequestDto;
import com.juryopt.orchestrator.dto.AssignmentResponseDto;
import com.juryopt.orchestrator.dto.ConflictDto;
import com.juryopt.orchestrator.dto.DefenseResponseDto;
import com.juryopt.orchestrator.dto.ProposedAssignmentDto;
import com.juryopt.orchestrator.exception.AssignmentConflictException;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.DefenseScheduleRepository;
import com.juryopt.orchestrator.repository.DefenseSlotRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssignmentService {

    private static final List<DefenseStatus> SCHEDULED_OR_PUBLISHED = List.of(
            DefenseStatus.SCHEDULED,
            DefenseStatus.PUBLISHED
    );

    private final DefenseRequestRepository defenseRepository;
    private final DefenseSlotRepository slotRepository;
    private final DefenseScheduleRepository scheduleRepository;
    private final TeacherUnavailabilityRepository teacherUnavailabilityRepository;
    private final OptimizerGrpcClient optimizerGrpcClient;

    public AssignmentService(DefenseRequestRepository defenseRepository,
                             DefenseSlotRepository slotRepository,
                             DefenseScheduleRepository scheduleRepository,
                             TeacherUnavailabilityRepository teacherUnavailabilityRepository,
                             OptimizerGrpcClient optimizerGrpcClient) {
        this.defenseRepository = defenseRepository;
        this.slotRepository = slotRepository;
        this.scheduleRepository = scheduleRepository;
        this.teacherUnavailabilityRepository = teacherUnavailabilityRepository;
        this.optimizerGrpcClient = optimizerGrpcClient;
    }

    @Transactional
    public AssignmentResponseDto assign(Long id, AssignmentRequestDto request) {
        DefenseRequest defense = defenseRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Demande de soutenance introuvable avec l'id " + id
                ));

        if (defense.getStatus() != DefenseStatus.ELIGIBLE && defense.getStatus() != DefenseStatus.SCHEDULED) {
            throw new BusinessRuleException(
                    "Impossible d'affecter ou déplacer une demande au statut " + defense.getStatus()
                            + " (seuls les statuts ELIGIBLE et SCHEDULED sont autorisés ; PROVISIONAL_PENDING_CLEARANCE et PUBLISHED sont refusés)."
            );
        }

        if (isBlank(defense.getSupervisorCode())
                || isBlank(defense.getPresidentCode())
                || isBlank(defense.getRapporteurCode())) {
            throw new BusinessRuleException(
                    "Impossible d'affecter ou déplacer manuellement la demande " + defense.getId()
                            + " car son jury est incomplet. Complétez le jury ou lancez une optimisation."
            );
        }

        DefenseSlot slot = slotRepository.findBySlotCodeAndRoomCode(request.slotCode(), request.roomCode())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Créneau introuvable pour le couple (" + request.slotCode() + ", " + request.roomCode() + ")"
                ));

        if (!slot.isAvailable()) {
            throw new BusinessRuleException(
                    "Le créneau " + request.slotCode() + " dans la salle " + request.roomCode()
                            + " n'est pas disponible (available = false)."
            );
        }

        List<String> juryCodes = List.of(
                defense.getSupervisorCode(),
                defense.getPresidentCode(),
                defense.getRapporteurCode()
        );
        for (String teacherCode : juryCodes) {
            if (teacherUnavailabilityRepository.existsByTeacherCodeAndSlotCode(teacherCode, request.slotCode())) {
                throw new BusinessRuleException(
                        "L'enseignant " + teacherCode + " est indisponible sur le créneau " + request.slotCode() + "."
                );
            }
        }

        List<ProposedAssignmentDto> proposedAssignments = buildProposedAssignments(defense, request.slotCode(), request.roomCode());
        List<ConflictDto> allConflicts = optimizerGrpcClient.evaluateSchedule(proposedAssignments);

        String targetRequestId = String.valueOf(defense.getId());
        List<ConflictDto> concernedConflicts = allConflicts.stream()
                .filter(c -> c.requestIds() != null && c.requestIds().contains(targetRequestId))
                .toList();

        if (!concernedConflicts.isEmpty()) {
            throw new AssignmentConflictException(
                    concernedConflicts,
                    "Conflit détecté pour la demande " + defense.getId()
                            + " sur le créneau " + request.slotCode() + " / salle " + request.roomCode() + "."
            );
        }

        defense.setAssignedSlotCode(request.slotCode());
        defense.setAssignedRoomCode(request.roomCode());
        defense.setStatus(DefenseStatus.SCHEDULED);
        DefenseRequest savedDefense = defenseRepository.save(defense);

        Optional<DefenseSchedule> latestScheduleOpt = scheduleRepository.findTopByOrderByIdDesc();
        if (latestScheduleOpt.isPresent() && latestScheduleOpt.get().getStatus() == ScheduleStatus.DRAFT) {
            DefenseSchedule latestDraft = latestScheduleOpt.get();
            latestDraft.setConflictCount(allConflicts.size());
            scheduleRepository.save(latestDraft);
        }

        return new AssignmentResponseDto(DefenseResponseDto.from(savedDefense), allConflicts);
    }

    private List<ProposedAssignmentDto> buildProposedAssignments(DefenseRequest targetDefense,
                                                                 String newSlotCode,
                                                                 String newRoomCode) {
        List<DefenseRequest> assignedDefenses = defenseRepository.findByStatusInOrderByIdAsc(SCHEDULED_OR_PUBLISHED);
        List<ProposedAssignmentDto> result = new ArrayList<>();
        boolean replacedTarget = false;

        for (DefenseRequest item : assignedDefenses) {
            boolean isTarget = item.getId().equals(targetDefense.getId());
            if (!isTarget && (item.getAssignedSlotCode() == null || item.getAssignedRoomCode() == null)) {
                continue;
            }
            String slotCode = isTarget ? newSlotCode : item.getAssignedSlotCode();
            String roomCode = isTarget ? newRoomCode : item.getAssignedRoomCode();
            result.add(new ProposedAssignmentDto(
                    String.valueOf(item.getId()),
                    slotCode,
                    roomCode,
                    item.getSupervisorCode(),
                    item.getPresidentCode(),
                    item.getRapporteurCode()
            ));
            if (isTarget) {
                replacedTarget = true;
            }
        }

        if (!replacedTarget) {
            result.add(new ProposedAssignmentDto(
                    String.valueOf(targetDefense.getId()),
                    newSlotCode,
                    newRoomCode,
                    targetDefense.getSupervisorCode(),
                    targetDefense.getPresidentCode(),
                    targetDefense.getRapporteurCode()
            ));
        }

        return result;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}