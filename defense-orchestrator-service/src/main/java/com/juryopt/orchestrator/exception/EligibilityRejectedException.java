package com.juryopt.orchestrator.exception;

public class EligibilityRejectedException extends BusinessRuleException {

    private final String studentMatricule;
    private final String reason;
    private final int creditsEarned;
    private final int requiredCredits;

    public EligibilityRejectedException(String studentMatricule,
                                        String reason,
                                        int creditsEarned,
                                        int requiredCredits,
                                        String message) {
        super(message);
        this.studentMatricule = studentMatricule;
        this.reason = reason;
        this.creditsEarned = creditsEarned;
        this.requiredCredits = requiredCredits;
    }

    public String getStudentMatricule() {
        return studentMatricule;
    }

    public String getReason() {
        return reason;
    }

    public int getCreditsEarned() {
        return creditsEarned;
    }

    public int getRequiredCredits() {
        return requiredCredits;
    }
}