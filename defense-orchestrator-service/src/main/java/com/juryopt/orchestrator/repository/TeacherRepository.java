package com.juryopt.orchestrator.repository;

import com.juryopt.orchestrator.domain.Teacher;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeacherRepository extends JpaRepository<Teacher, Long> {

    boolean existsByCode(String code);

    Optional<Teacher> findByCode(String code);

    List<Teacher> findAllByOrderByCodeAsc();
}