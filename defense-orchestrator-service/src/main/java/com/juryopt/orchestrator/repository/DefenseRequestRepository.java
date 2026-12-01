package com.juryopt.orchestrator.repository;

import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DefenseRequestRepository extends JpaRepository<DefenseRequest, Long> {

    boolean existsByStudentMatricule(String studentMatricule);

    boolean existsByStudentMatriculeAndIdNot(String studentMatricule, Long id);

    Optional<DefenseRequest> findByStudentMatricule(String studentMatricule);

    boolean existsByAssignedSlotCodeAndAssignedRoomCode(String assignedSlotCode, String assignedRoomCode);

    boolean existsByAssignedSlotCodeAndAssignedRoomCodeAndStatusIn(
            String assignedSlotCode,
            String assignedRoomCode,
            Collection<DefenseStatus> statuses
    );

    List<DefenseRequest> findByStatusInOrderByIdAsc(Collection<DefenseStatus> statuses);

    List<DefenseRequest> findByStatusOrderByIdAsc(DefenseStatus status);

    List<DefenseRequest> findByStatusAndAssignedSlotCode(DefenseStatus status, String assignedSlotCode);
}

