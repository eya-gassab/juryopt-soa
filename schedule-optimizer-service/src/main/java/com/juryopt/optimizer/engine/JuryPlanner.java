package com.juryopt.optimizer.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * Moteur de planification en Java pur (sans Spring ni gRPC).
 *
 * 1. Placement : la soutenance la plus contrainte d'abord, jury choisi parmi
 *    les enseignants disponibles les moins chargés, retour arrière borné.
 * 2. Équilibrage : 3 passes qui déplacent des rôles de jury des enseignants
 *    les plus chargés vers les moins chargés.
 *
 * Garanties du résultat : aucune salle ni enseignant en double sur un créneau,
 * aucune indisponibilité violée, trois membres de jury distincts.
 * Les membres de jury déjà fournis ne sont jamais remplacés.
 *
 * Replanification stable : si des soutenances ont une affectation précédente,
 * celles qui restent valides ne bougent pas ; seules les autres sont recalculées,
 * et l'équilibrage est désactivé pour ne pas modifier des jurys déjà annoncés.
 */
public class JuryPlanner {

    private static final int MAX_STEPS_PER_ATTEMPT = 2_000;
    private static final int MAX_ATTEMPTS = 40;
    private static final long TIME_BUDGET_NANOS = 2_000_000_000L;

    /** Affectation du calcul précédent. Les codes de jury concernent les rôles « à composer ». */
    public record Previous(String slotCode, String roomCode, String presidentCode, String rapporteurCode) {}

    /** presidentCode / rapporteurCode vides = « à composer ». previous = null pour une nouvelle demande. */
    public record DefenseSpec(String requestId, String supervisorCode,
                              String presidentCode, String rapporteurCode, Previous previous) {
        public DefenseSpec(String requestId, String supervisorCode, String presidentCode, String rapporteurCode) {
            this(requestId, supervisorCode, presidentCode, rapporteurCode, null);
        }
    }

    public record SlotSpec(String slotCode, String roomCode) {}

    public record TeacherSpec(String code, Set<String> unavailableSlotCodes) {}

    public record Placement(String requestId, String slotCode, String roomCode,
                            String supervisorCode, String presidentCode, String rapporteurCode) {}

    /** État du planning après une étape. balanceScore = écart-type de la charge, loadGap = max - min. */
    public record Snapshot(List<Placement> placements, double balanceScore, int loadGap) {}

    /** composedRoles = nombre de rôles choisis par le moteur. */
    public record Plan(int composedRoles, Snapshot placement, List<Snapshot> balancingPasses) {
        public Snapshot result() {
            return balancingPasses.get(balancingPasses.size() - 1);
        }
    }

    /** Aucun planning respectant les contraintes n'a été trouvé. */
    public static class InfeasibleScheduleException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public InfeasibleScheduleException(String message) {
            super(message);
        }
    }

    public Plan plan(List<DefenseSpec> defenses, List<SlotSpec> slots, List<TeacherSpec> teachers) {
        return new Search(defenses, slots, teachers).run();
    }

    /** Une soutenance en cours de construction. */
    private static final class Item {
        final DefenseSpec spec;
        final String[] jury = new String[3]; // 0 encadrant, 1 président, 2 rapporteur
        final boolean[] composed = new boolean[3];
        String slotCode;
        String roomCode;

        Item(DefenseSpec spec) {
            this.spec = spec;
            jury[0] = spec.supervisorCode();
            jury[1] = blankToNull(spec.presidentCode());
            jury[2] = blankToNull(spec.rapporteurCode());
            composed[1] = jury[1] == null;
            composed[2] = jury[2] == null;
        }

        private static String blankToNull(String s) {
            return s == null || s.isBlank() ? null : s;
        }

        boolean contains(String teacher) {
            return teacher.equals(jury[0]) || teacher.equals(jury[1]) || teacher.equals(jury[2]);
        }

        /** Membre qui tenait ce rôle au calcul précédent, ou null. */
        String previousJuror(int role) {
            if (spec.previous() == null || role == 0) {
                return null;
            }
            return blankToNull(role == 1 ? spec.previous().presidentCode() : spec.previous().rapporteurCode());
        }

        boolean wasPreviousJuror(String teacher) {
            return teacher.equals(previousJuror(1)) || teacher.equals(previousJuror(2));
        }

        int missingRoles() {
            return (composed[1] ? 1 : 0) + (composed[2] ? 1 : 0);
        }
    }

    private static final class Search {
        private final List<Item> items = new ArrayList<>();
        /** Enseignants que le moteur peut choisir comme président ou rapporteur. */
        private final List<String> pool = new ArrayList<>();
        /** Enseignants pris en compte dans la charge (pool + codes imposés). */
        private final Set<String> everyone = new LinkedHashSet<>();
        private final Map<String, Set<String>> unavailable = new HashMap<>();
        private final Map<String, List<String>> roomsBySlot = new LinkedHashMap<>();

        private final Map<String, Set<String>> freeRooms = new LinkedHashMap<>();
        private final Map<String, Set<String>> busy = new HashMap<>();
        private final Map<String, Integer> load = new TreeMap<>();
        private int steps;
        private Random random;

        Search(List<DefenseSpec> defenses, List<SlotSpec> slots, List<TeacherSpec> teachers) {
            for (SlotSpec slot : slots) {
                List<String> rooms = roomsBySlot.computeIfAbsent(slot.slotCode(), k -> new ArrayList<>());
                if (!rooms.contains(slot.roomCode())) {
                    rooms.add(slot.roomCode());
                }
            }
            for (TeacherSpec teacher : teachers) {
                unavailable.put(teacher.code(), new HashSet<>(teacher.unavailableSlotCodes()));
                pool.add(teacher.code());
            }
            for (DefenseSpec defense : defenses) {
                Item item = new Item(defense);
                validate(item);
                items.add(item);
            }
            everyone.addAll(pool);
            for (Item item : items) {
                for (String code : item.jury) {
                    if (code != null) {
                        everyone.add(code);
                    }
                }
            }
            // Sans liste d'enseignants, on compose parmi les codes déjà connus.
            if (pool.isEmpty()) {
                pool.addAll(everyone);
            }
            Collections.sort(pool);
        }

        private void validate(Item item) {
            if (item.jury[0] == null || item.jury[0].isBlank()) {
                throw new IllegalArgumentException(
                        "Encadrant manquant pour la demande " + item.spec.requestId() + ".");
            }
            String[] j = item.jury;
            if (j[0].equals(j[1]) || j[0].equals(j[2]) || (j[1] != null && j[1].equals(j[2]))) {
                throw new IllegalArgumentException(
                        "Les trois membres du jury doivent être distincts (demande " + item.spec.requestId() + ").");
            }
        }

        Plan run() {
            int capacity = roomsBySlot.values().stream().mapToInt(List::size).sum();
            if (capacity < items.size()) {
                throw new InfeasibleScheduleException(
                        "Créneaux insuffisants : " + capacity + " disponibles pour " + items.size() + " soutenances.");
            }
            reset();
            items.forEach(this::diagnose);
            // D'abord en gelant ce qui reste valide ; si cela bloque, tout peut bouger.
            boolean stable = items.stream().anyMatch(i -> i.spec.previous() != null);
            if (!(stable && place(true)) && !place(false)) {
                throw new InfeasibleScheduleException(
                        "Aucun planning sans conflit trouvé : ajoutez des créneaux ou des enseignants disponibles, "
                                + "ou réduisez les indisponibilités.");
            }

            int composedRoles = items.stream().mapToInt(Item::missingRoles).sum();
            Snapshot placement = snapshot();
            List<Snapshot> passes = new ArrayList<>(3);
            if (stable) {
                passes.addAll(List.of(placement, placement, placement));
            } else {
                improve(this::replaceDirectly);
                passes.add(snapshot());
                improve(this::replaceByChain);
                passes.add(snapshot());
                improve(() -> moveAndReplace() || replaceDirectly() || replaceByChain());
                passes.add(snapshot());
            }
            return new Plan(composedRoles, placement, passes);
        }

        // ---------- Placement ----------

        private boolean place(boolean keepPrevious) {
            long deadline = System.nanoTime() + TIME_BUDGET_NANOS;
            for (int attempt = 0; attempt < MAX_ATTEMPTS && System.nanoTime() < deadline; attempt++) {
                reset();
                steps = 0;
                random = new Random(attempt); // graine fixe : résultat reproductible
                List<Item> remaining = new ArrayList<>(items);
                if (keepPrevious) {
                    remaining.removeIf(this::keep);
                }
                if (backtrack(remaining)) {
                    return true;
                }
            }
            return false;
        }

        /** Replace la soutenance exactement comme avant, si tout est encore permis. */
        private boolean keep(Item item) {
            Previous previous = item.spec.previous();
            if (previous == null) {
                return false;
            }
            Set<String> rooms = freeRooms.get(previous.slotCode());
            if (rooms == null || !rooms.contains(previous.roomCode()) || !fixedMembersFree(item, previous.slotCode())) {
                return false;
            }
            List<String> candidates = candidates(item, previous.slotCode());
            Set<String> jurors = new HashSet<>();
            for (int role = 1; role < 3; role++) {
                if (item.composed[role]) {
                    String juror = item.previousJuror(role);
                    if (juror == null || !candidates.contains(juror) || !jurors.add(juror)) {
                        return false;
                    }
                }
            }
            for (int role = 1; role < 3; role++) {
                if (item.composed[role]) {
                    item.jury[role] = item.previousJuror(role);
                    load.merge(item.jury[role], 1, Integer::sum);
                }
            }
            occupy(item, previous.slotCode(), previous.roomCode());
            return true;
        }

        private void occupy(Item item, String slot, String room) {
            freeRooms.get(slot).remove(room);
            item.slotCode = slot;
            item.roomCode = room;
            Collections.addAll(busy.computeIfAbsent(slot, k -> new HashSet<>()), item.jury);
        }

        private void reset() {
            freeRooms.clear();
            roomsBySlot.forEach((slot, rooms) -> freeRooms.put(slot, new LinkedHashSet<>(rooms)));
            busy.clear();
            load.clear();
            everyone.forEach(code -> load.put(code, 0));
            for (Item item : items) {
                for (int role = 0; role < 3; role++) {
                    if (item.composed[role]) {
                        item.jury[role] = null;
                    } else {
                        load.merge(item.jury[role], 1, Integer::sum);
                    }
                }
                item.slotCode = null;
                item.roomCode = null;
            }
        }

        /** Explique clairement pourquoi une soutenance ne peut être placée nulle part. */
        private void diagnose(Item item) {
            if (!feasibleSlots(item).isEmpty()) {
                return;
            }
            for (String code : item.jury) {
                if (code != null && roomsBySlot.keySet().stream().noneMatch(slot -> isAvailable(code, slot))) {
                    throw new InfeasibleScheduleException("L'enseignant " + code
                            + " n'a aucun créneau disponible (demande " + item.spec.requestId() + ").");
                }
            }
            throw new InfeasibleScheduleException("Aucun créneau ne permet de réunir un jury complet pour la demande "
                    + item.spec.requestId() + " (encadrant " + item.jury[0] + ").");
        }

        private boolean backtrack(List<Item> remaining) {
            if (remaining.isEmpty()) {
                return true;
            }
            if (++steps > MAX_STEPS_PER_ATTEMPT) {
                return false;
            }
            // Le plus contraint d'abord. Si une soutenance n'a plus d'option, on revient en arrière.
            Item next = null;
            List<String> options = null;
            for (Item item : remaining) {
                List<String> slots = feasibleSlots(item);
                if (slots.isEmpty()) {
                    return false;
                }
                if (next == null || slots.size() < options.size()
                        || (slots.size() == options.size() && supervisorLoad(item) > supervisorLoad(next))) {
                    next = item;
                    options = slots;
                }
            }
            // Créneaux les moins remplis d'abord (les égalités sont mélangées aux essais suivants).
            if (random.nextInt() % 2 == 0) {
                Collections.shuffle(options, random);
            }
            options.sort(Comparator.comparingInt(slot -> -freeRooms.get(slot).size()));
            Previous previous = next.spec.previous();
            if (previous != null && options.remove(previous.slotCode())) {
                options.add(0, previous.slotCode()); // l'ancien horaire en premier
            }
            remaining.remove(next);
            for (String slot : options) {
                assign(next, slot);
                if (backtrack(remaining)) {
                    return true;
                }
                unassign(next);
                if (steps > MAX_STEPS_PER_ATTEMPT) {
                    break;
                }
            }
            remaining.add(next);
            return false;
        }

        private int supervisorLoad(Item item) {
            return load.get(item.jury[0]);
        }

        private List<String> feasibleSlots(Item item) {
            List<String> result = new ArrayList<>();
            for (String slot : freeRooms.keySet()) {
                if (!freeRooms.get(slot).isEmpty() && fixedMembersFree(item, slot)
                        && candidates(item, slot).size() >= item.missingRoles()) {
                    result.add(slot);
                }
            }
            return result;
        }

        private boolean fixedMembersFree(Item item, String slot) {
            for (int role = 0; role < 3; role++) {
                if (!item.composed[role] && !isFree(item.jury[role], slot)) {
                    return false;
                }
            }
            return true;
        }

        private boolean isAvailable(String teacher, String slot) {
            return !unavailable.getOrDefault(teacher, Set.of()).contains(slot);
        }

        private boolean isFree(String teacher, String slot) {
            return isAvailable(teacher, slot) && !busy.getOrDefault(slot, Set.of()).contains(teacher);
        }

        private List<String> candidates(Item item, String slot) {
            List<String> result = new ArrayList<>();
            for (String teacher : pool) {
                if (!item.contains(teacher) && isFree(teacher, slot)) {
                    result.add(teacher);
                }
            }
            return result;
        }

        private void assign(Item item, String slot) {
            List<String> choices = candidates(item, slot);
            Collections.shuffle(choices, random);
            // Anciens membres d'abord, puis les moins chargés.
            choices.sort(Comparator.<String>comparingInt(t -> item.wasPreviousJuror(t) ? 0 : 1)
                    .thenComparingInt(load::get));
            for (int role = 1; role < 3; role++) {
                if (item.composed[role]) {
                    // Chacun reprend son rôle s'il est toujours possible.
                    String juror = item.previousJuror(role);
                    if (juror == null || !choices.contains(juror)) {
                        juror = choices.stream()
                                .filter(t -> !t.equals(item.previousJuror(1)) && !t.equals(item.previousJuror(2)))
                                .findFirst()
                                .orElse(choices.get(0));
                    }
                    choices.remove(juror);
                    item.jury[role] = juror;
                    load.merge(juror, 1, Integer::sum);
                }
            }
            Previous previous = item.spec.previous();
            String room = previous != null && freeRooms.get(slot).contains(previous.roomCode())
                    ? previous.roomCode()
                    : freeRooms.get(slot).iterator().next();
            occupy(item, slot, room);
        }

        private void unassign(Item item) {
            for (String teacher : item.jury) {
                busy.get(item.slotCode).remove(teacher);
            }
            for (int role = 1; role < 3; role++) {
                if (item.composed[role]) {
                    load.merge(item.jury[role], -1, Integer::sum);
                    item.jury[role] = null;
                }
            }
            freeRooms.get(item.slotCode).add(item.roomCode);
            item.slotCode = null;
            item.roomCode = null;
        }

        // ---------- Équilibrage ----------
        // Chaque mouvement transfère un rôle d'un enseignant vers un autre qui en a au moins 2 de moins :
        // la somme des carrés des charges diminue strictement, donc les boucles se terminent.

        private interface Move {
            boolean apply();
        }

        private void improve(Move move) {
            while (move.apply()) {
                // on répète tant qu'un mouvement améliore la répartition
            }
        }

        private List<String> byLoadDescending() {
            List<String> teachers = new ArrayList<>(everyone);
            teachers.sort(Comparator.<String>comparingInt(load::get).reversed().thenComparing(c -> c));
            return teachers;
        }

        private List<String> lighterThan(String heavy) {
            return pool.stream()
                    .filter(t -> load.get(heavy) - load.get(t) >= 2)
                    .sorted(Comparator.<String>comparingInt(load::get).thenComparing(c -> c))
                    .toList();
        }

        private boolean replaceDirectly() {
            for (String heavy : byLoadDescending()) {
                for (String light : lighterThan(heavy)) {
                    for (Item item : items) {
                        int role = composedRoleOf(item, heavy);
                        if (role > 0 && !item.contains(light) && isFree(light, item.slotCode)) {
                            replace(item, role, light);
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /** heavy cède un rôle à middle, qui en cède un autre à light. */
        private boolean replaceByChain() {
            for (String heavy : byLoadDescending()) {
                for (String light : lighterThan(heavy)) {
                    for (Item first : items) {
                        int firstRole = composedRoleOf(first, heavy);
                        if (firstRole < 0) {
                            continue;
                        }
                        for (String middle : pool) {
                            if (middle.equals(light) || first.contains(middle) || !isFree(middle, first.slotCode)) {
                                continue;
                            }
                            for (Item second : items) {
                                int secondRole = composedRoleOf(second, middle);
                                if (second != first && secondRole > 0 && !second.contains(light)
                                        && isFree(light, second.slotCode)) {
                                    replace(second, secondRole, light);
                                    replace(first, firstRole, middle);
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
            return false;
        }

        /** Déplace une soutenance vers un autre créneau pour qu'un enseignant moins chargé puisse y siéger. */
        private boolean moveAndReplace() {
            for (String heavy : byLoadDescending()) {
                for (String light : lighterThan(heavy)) {
                    for (Item item : items) {
                        int role = composedRoleOf(item, heavy);
                        if (role < 0 || item.contains(light)) {
                            continue;
                        }
                        for (String slot : freeRooms.keySet()) {
                            if (slot.equals(item.slotCode) || freeRooms.get(slot).isEmpty() || !isFree(light, slot)
                                    || !othersFree(item, role, slot)) {
                                continue;
                            }
                            moveAndReplace(item, role, light, slot);
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private boolean othersFree(Item item, int excludedRole, String slot) {
            for (int role = 0; role < 3; role++) {
                if (role != excludedRole && !isFree(item.jury[role], slot)) {
                    return false;
                }
            }
            return true;
        }

        private void moveAndReplace(Item item, int role, String teacher, String slot) {
            // On libère l'ancien créneau avant de changer le jury : l'ancien membre reste
            // marqué occupé ailleurs s'il siège déjà sur le nouveau créneau.
            for (String member : item.jury) {
                busy.get(item.slotCode).remove(member);
            }
            freeRooms.get(item.slotCode).add(item.roomCode);
            load.merge(item.jury[role], -1, Integer::sum);
            load.merge(teacher, 1, Integer::sum);
            item.jury[role] = teacher;
            item.slotCode = slot;
            item.roomCode = freeRooms.get(slot).iterator().next();
            freeRooms.get(slot).remove(item.roomCode);
            Collections.addAll(busy.computeIfAbsent(slot, k -> new HashSet<>()), item.jury);
        }

        private int composedRoleOf(Item item, String teacher) {
            for (int role = 1; role < 3; role++) {
                if (item.composed[role] && teacher.equals(item.jury[role])) {
                    return role;
                }
            }
            return -1;
        }

        private void replace(Item item, int role, String teacher) {
            String previous = item.jury[role];
            busy.get(item.slotCode).remove(previous);
            busy.get(item.slotCode).add(teacher);
            load.merge(previous, -1, Integer::sum);
            load.merge(teacher, 1, Integer::sum);
            item.jury[role] = teacher;
        }

        // ---------- Mesures ----------

        private Snapshot snapshot() {
            List<Placement> placements = items.stream()
                    .map(i -> new Placement(i.spec.requestId(), i.slotCode, i.roomCode,
                            i.jury[0], i.jury[1], i.jury[2]))
                    .toList();
            double mean = load.values().stream().mapToInt(Integer::intValue).average().orElse(0.0);
            double variance = load.values().stream()
                    .mapToDouble(c -> (c - mean) * (c - mean))
                    .average()
                    .orElse(0.0);
            int max = load.values().stream().mapToInt(Integer::intValue).max().orElse(0);
            int min = load.values().stream().mapToInt(Integer::intValue).min().orElse(0);
            return new Snapshot(placements, Math.round(Math.sqrt(variance) * 1000.0) / 1000.0, max - min);
        }
    }
}