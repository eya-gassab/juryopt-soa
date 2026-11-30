package com.juryopt.orchestrator.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Constraint(validatedBy = SlotBatchValidator.class)
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidSlotBatch {
    String message() default "Paramètres de génération de créneaux invalides";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}