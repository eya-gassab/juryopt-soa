package com.juryopt.orchestrator.service;

import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.dto.SlotBatchRequestDto;
import com.juryopt.orchestrator.dto.SlotBatchResponseDto;
import com.juryopt.orchestrator.dto.SlotRequestDto;
import com.juryopt.orchestrator.dto.SlotResponseDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.DuplicateResourceException;
import com.juryopt.orchestrator.exception.ResourceNotFoundException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.DefenseSlotRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotService {

    private static final List<DefenseStatus> ACTIVE_ASSIGNED_STATUSES = List.of(
            DefenseStatus.SCHEDULED,
            DefenseStatus.PUBLISHED
    );

    private final DefenseSlotRepository slotRepository;
    private final DefenseRequestRepository defenseRepository;

    public SlotService(DefenseSlotRepository slotRepository,
                       DefenseRequestRepository defenseRepository) {
        this.slotRepository = slotRepository;
        this.defenseRepository = defenseRepository;
    }

    @Transactional
    public SlotResponseDto create(SlotRequestDto dto) {
        if (slotRepository.existsBySlotCodeAndRoomCode(dto.slotCode(), dto.roomCode())) {
            throw new DuplicateResourceException(
                    "Le créneau " + dto.slotCode() + " dans la salle " + dto.roomCode() + " existe déjà."
            );
        }

        boolean available = dto.available() == null || dto.available();
        DefenseSlot slot = new DefenseSlot(dto.slotCode(), dto.roomCode(), available);
        return SlotResponseDto.from(slotRepository.save(slot));
    }

    @Transactional(readOnly = true)
    public List<SlotResponseDto> findAll() {
        return slotRepository.findAll().stream()
                .map(SlotResponseDto::from)
                .toList();
    }

    @Transactional
    public void delete(Long id) {
        DefenseSlot slot = slotRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Créneau introuvable avec l'id " + id
                ));

        boolean hasAssignedDefense = defenseRepository.existsByAssignedSlotCodeAndAssignedRoomCodeAndStatusIn(
                slot.getSlotCode(),
                slot.getRoomCode(),
                ACTIVE_ASSIGNED_STATUSES
        );
        if (hasAssignedDefense) {
            throw new BusinessRuleException(
                    "Impossible de supprimer le créneau " + slot.getSlotCode()
                            + " dans la salle " + slot.getRoomCode()
                            + " : une soutenance SCHEDULED ou PUBLISHED y est affectée."
            );
        }

        slotRepository.delete(slot);
    }

    @Transactional
    public SlotBatchResponseDto createBatch(SlotBatchRequestDto request) {
        int requested = request.dates().size() * request.times().size() * request.rooms().size();
        int created = 0;
        int skipped = 0;
        List<SlotResponseDto> createdSlots = new ArrayList<>();

        for (String date : request.dates()) {
            for (String time : request.times()) {
                String slotCode = date + "_" + time;
                for (String roomCode : request.rooms()) {
                    if (slotRepository.existsBySlotCodeAndRoomCode(slotCode, roomCode)) {
                        skipped++;
                    } else {
                        DefenseSlot saved = slotRepository.save(new DefenseSlot(slotCode, roomCode, true));
                        created++;
                        createdSlots.add(SlotResponseDto.from(saved));
                    }
                }
            }
        }

        return new SlotBatchResponseDto(requested, created, skipped, createdSlots);
    }
}