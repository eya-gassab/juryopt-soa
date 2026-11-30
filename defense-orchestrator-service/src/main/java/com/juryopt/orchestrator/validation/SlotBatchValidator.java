package com.juryopt.orchestrator.validation;

import com.juryopt.orchestrator.dto.SlotBatchRequestDto;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

public class SlotBatchValidator implements ConstraintValidator<ValidSlotBatch, SlotBatchRequestDto> {

    private static final int MAX_DATES = 31;
    private static final int MAX_TIMES = 24;
    private static final int MAX_ROOMS = 20;
    private static final int MAX_TOTAL_SLOTS = 500;

    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern TIME_PATTERN = Pattern.compile("^\\d{2}:\\d{2}$");
    private static final Pattern ROOM_PATTERN = Pattern.compile("^[A-Z]+-[A-Z0-9]+$");

    private static final DateTimeFormatter STRICT_DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    @Override
    public boolean isValid(SlotBatchRequestDto value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }

        boolean valid = true;
        context.disableDefaultConstraintViolation();

        if (value.dates() == null || value.dates().isEmpty()) {
            addViolation(context, "dates", "La liste des dates ne doit pas être vide");
            valid = false;
        } else {
            if (value.dates().size() > MAX_DATES) {
                addViolation(context, "dates", "Le nombre de dates ne doit pas dépasser " + MAX_DATES);
                valid = false;
            }
            for (String date : value.dates()) {
                if (date == null || !DATE_PATTERN.matcher(date).matches() || !isValidRealDate(date)) {
                    addViolation(context, "dates",
                            "Date invalide '" + date + "' : format attendu AAAA-MM-JJ avec une date réelle");
                    valid = false;
                }
            }
        }

        if (value.times() == null || value.times().isEmpty()) {
            addViolation(context, "times", "La liste des horaires ne doit pas être vide");
            valid = false;
        } else {
            if (value.times().size() > MAX_TIMES) {
                addViolation(context, "times", "Le nombre d'horaires ne doit pas dépasser " + MAX_TIMES);
                valid = false;
            }
            for (String time : value.times()) {
                if (time == null || !TIME_PATTERN.matcher(time).matches() || !isValidTime(time)) {
                    addViolation(context, "times",
                            "Horaire invalide '" + time + "' : format attendu HH:mm");
                    valid = false;
                }
            }
        }

        if (value.rooms() == null || value.rooms().isEmpty()) {
            addViolation(context, "rooms", "La liste des salles ne doit pas être vide");
            valid = false;
        } else {
            if (value.rooms().size() > MAX_ROOMS) {
                addViolation(context, "rooms", "Le nombre de salles ne doit pas dépasser " + MAX_ROOMS);
                valid = false;
            }
            for (String room : value.rooms()) {
                if (room == null || !ROOM_PATTERN.matcher(room).matches()) {
                    addViolation(context, "rooms",
                            "Code salle invalide '" + room + "' : format attendu SALLE-A1");
                    valid = false;
                }
            }
        }

        if (value.dates() != null && value.times() != null && value.rooms() != null) {
            long total = (long) value.dates().size() * value.times().size() * value.rooms().size();
            if (total > MAX_TOTAL_SLOTS) {
                addViolation(context, "dates",
                        "Nombre total de créneaux (" + total + ") supérieur à la limite autorisée (" + MAX_TOTAL_SLOTS + ")");
                valid = false;
            }
        }

        return valid;
    }

    private boolean isValidRealDate(String date) {
        try {
            LocalDate.parse(date, STRICT_DATE_FORMATTER);
            return true;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private boolean isValidTime(String time) {
        try {
            LocalTime.parse(time, TIME_FORMATTER);
            return true;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private void addViolation(ConstraintValidatorContext context, String property, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(property)
                .addConstraintViolation();
    }
}