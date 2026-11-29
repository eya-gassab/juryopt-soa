package com.juryopt.orchestrator.exception;

public class StudentNotFoundException extends ResourceNotFoundException {

    private final String studentMatricule;

    public StudentNotFoundException(String studentMatricule, String message) {
        super(message);
        this.studentMatricule = studentMatricule;
    }

    public String getStudentMatricule() {
        return studentMatricule;
    }
}