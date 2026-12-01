package com.juryopt.optimizer.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.juryopt.optimizer.engine.JuryPlanner.DefenseSpec;
import com.juryopt.optimizer.engine.JuryPlanner.Placement;
import com.juryopt.optimizer.engine.JuryPlanner.Plan;
import com.juryopt.optimizer.engine.JuryPlanner.Previous;
import com.juryopt.optimizer.engine.JuryPlanner.SlotSpec;
import com.juryopt.optimizer.engine.JuryPlanner.TeacherSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JuryPlannerStabilityTest {

    private final JuryPlanner planner = new JuryPlanner();
    private final List<SlotSpec> slots = List.of(
            new SlotSpec("S1", "A1"), new SlotSpec("S1", "A2"),
            new SlotSpec("S2", "A1"), new SlotSpec("S2", "A2"));

    @Test
    void plan_whenNothingChanged_shouldKeepEverything() {
        List<TeacherSpec> teachers = teachers(8);
        List<DefenseSpec> defenses = fresh("PROF-1", "PROF-2", "PROF-3");
        List<Placement> before = planner.plan(defenses, slots, teachers).result().placements();

        Plan again = planner.plan(remember(defenses, before), slots, teachers);

        assertThat(again.result().placements()).isEqualTo(before);
    }

    @Test
    void plan_whenOneJurorWithdraws_shouldReplaceHimAndKeepSlot() {
        List<DefenseSpec> defenses = List.of(
                new DefenseSpec("1", "PROF-1", "", "", new Previous("S1", "A1", "PROF-2", "PROF-3")));
        List<TeacherSpec> teachers = new ArrayList<>(teachers(4));
        teachers.set(1, new TeacherSpec("PROF-2", Set.of("S1")));

        Placement result = planner.plan(defenses, slots, teachers).result().placements().get(0);

        assertThat(result).isEqualTo(new Placement("1", "S1", "A1", "PROF-1", "PROF-4", "PROF-3"));
    }

    @Test
    void plan_whenSupervisorWithdraws_shouldMoveSlotButKeepJury() {
        List<DefenseSpec> defenses = List.of(
                new DefenseSpec("1", "PROF-1", "", "", new Previous("S1", "A2", "PROF-2", "PROF-3")));
        List<TeacherSpec> teachers = new ArrayList<>(teachers(5));
        teachers.set(0, new TeacherSpec("PROF-1", Set.of("S1")));

        Placement result = planner.plan(defenses, slots, teachers).result().placements().get(0);

        assertThat(result).isEqualTo(new Placement("1", "S2", "A2", "PROF-1", "PROF-2", "PROF-3"));
    }

    @Test
    void plan_whenOneDefenseIsAffected_shouldNotTouchTheOthers() {
        List<TeacherSpec> teachers = teachers(10);
        List<DefenseSpec> defenses = fresh("PROF-1", "PROF-2", "PROF-3");
        List<Placement> before = planner.plan(defenses, slots, teachers).result().placements();
        Placement victim = before.get(0);
        List<TeacherSpec> after = teachers.stream()
                .map(t -> t.code().equals(victim.supervisorCode())
                        ? new TeacherSpec(t.code(), Set.of(victim.slotCode())) : t)
                .toList();

        List<Placement> now = planner.plan(remember(defenses, before), slots, after).result().placements();

        assertThat(now.get(0).slotCode()).isNotEqualTo(victim.slotCode());
        assertThat(now.subList(1, 3)).isEqualTo(before.subList(1, 3));
    }

    @Test
    void plan_whenPreviousSlotWasDeleted_shouldPlaceElsewhere() {
        List<DefenseSpec> defenses = List.of(
                new DefenseSpec("1", "PROF-1", "", "", new Previous("S9", "A1", "PROF-2", "PROF-3")));

        Placement result = planner.plan(defenses, slots, teachers(4)).result().placements().get(0);

        assertThat(result.slotCode()).isIn("S1", "S2");
        assertThat(result.presidentCode()).isEqualTo("PROF-2");
    }

    @Test
    void plan_whenKeptDefensesBlockANewOne_shouldMoveThemRatherThanFail() {
        List<DefenseSpec> defenses = List.of(
                new DefenseSpec("1", "PROF-1", "PROF-2", "PROF-3", new Previous("S1", "A1", "", "")),
                new DefenseSpec("2", "PROF-4", "PROF-5", "PROF-6"));
        List<TeacherSpec> teachers = new ArrayList<>(teachers(6));
        teachers.set(3, new TeacherSpec("PROF-4", Set.of("S2")));
        List<SlotSpec> two = List.of(new SlotSpec("S1", "A1"), new SlotSpec("S2", "A1"));

        List<Placement> result = planner.plan(defenses, two, teachers).result().placements();

        assertThat(result).extracting(Placement::slotCode).containsExactly("S2", "S1");
    }

    @Test
    void plan_withTwoPreviousOnSameRoom_shouldSeparateThem() {
        Previous same = new Previous("S1", "A1", "", "");
        List<Placement> result = planner.plan(List.of(
                        new DefenseSpec("1", "PROF-1", "PROF-2", "PROF-3", same),
                        new DefenseSpec("2", "PROF-4", "PROF-5", "PROF-6", same)), slots, List.of())
                .result().placements();

        assertThat(new HashSet<>(result.stream().map(p -> p.slotCode() + p.roomCode()).toList())).hasSize(2);
    }

    private static List<DefenseSpec> fresh(String... supervisors) {
        List<DefenseSpec> result = new ArrayList<>();
        for (int i = 0; i < supervisors.length; i++) {
            result.add(new DefenseSpec(String.valueOf(i + 1), supervisors[i], "", ""));
        }
        return result;
    }

    private static List<DefenseSpec> remember(List<DefenseSpec> defenses, List<Placement> placements) {
        List<DefenseSpec> result = new ArrayList<>();
        for (int i = 0; i < defenses.size(); i++) {
            DefenseSpec d = defenses.get(i);
            Placement p = placements.get(i);
            result.add(new DefenseSpec(d.requestId(), d.supervisorCode(), "", "",
                    new Previous(p.slotCode(), p.roomCode(), p.presidentCode(), p.rapporteurCode())));
        }
        return result;
    }

    private static List<TeacherSpec> teachers(int count) {
        String[] codes = new String[count];
        Arrays.setAll(codes, i -> "PROF-" + (i + 1));
        return Arrays.stream(codes).map(c -> new TeacherSpec(c, Set.of())).toList();
    }
}
