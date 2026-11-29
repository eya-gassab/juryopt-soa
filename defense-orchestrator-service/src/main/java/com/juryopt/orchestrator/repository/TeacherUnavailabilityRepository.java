package com.juryopt.orchestrator.repository;

import com.juryopt.orchestrator.domain.TeacherUnavailability;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeacherUnavailabilityRepository extends JpaRepository<TeacherUnavailability, Long> {

    boolean existsByTeacherCodeAndSlotCode(String teacherCode, String slotCode);

    List<TeacherUnavailability> findByTeacherCodeOrderBySlotCodeAsc(String teacherCode);

    Optional<TeacherUnavailability> findByIdAndTeacherCode(Long id, String teacherCode);
}