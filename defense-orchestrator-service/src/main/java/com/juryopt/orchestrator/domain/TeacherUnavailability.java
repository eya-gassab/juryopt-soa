package com.juryopt.orchestrator.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.Objects;

@Entity
@Table(
        name = "teacher_unavailabilities",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_teacher_unavailability_teacher_slot",
                columnNames = {"teacher_code", "slot_code"}
        )
)
public class TeacherUnavailability {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "teacher_code", length = 20, nullable = false)
    private String teacherCode;

    @Column(name = "slot_code", length = 30, nullable = false)
    private String slotCode;

    protected TeacherUnavailability() {
    }

    public TeacherUnavailability(String teacherCode, String slotCode) {
        this.teacherCode = teacherCode;
        this.slotCode = slotCode;
    }

    public Long getId() {
        return id;
    }

    public String getTeacherCode() {
        return teacherCode;
    }

    public String getSlotCode() {
        return slotCode;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TeacherUnavailability other)) {
            return false;
        }
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}