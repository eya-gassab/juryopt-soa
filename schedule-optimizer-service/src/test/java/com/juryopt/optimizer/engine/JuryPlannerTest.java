package com.juryopt.optimizer.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.juryopt.optimizer.engine.JuryPlanner.DefenseSpec;
import com.juryopt.optimizer.engine.JuryPlanner.InfeasibleScheduleException;
import com.juryopt.optimizer.engine.JuryPlanner.Placement;
import com.juryopt.optimizer.engine.JuryPlanner.Plan;
import com.juryopt.optimizer.engine.JuryPlanner.SlotSpec;
import com.juryopt.optimizer.engine.JuryPlanner.Snapshot;
import com.juryopt.optimizer.engine.JuryPlanner.TeacherSpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JuryPlannerTest {

    private final JuryPlanner planner = new JuryPlanner();

    // ---------- Les 4 garanties sur le jeu de démonstration (40 soutenances, 14 enseignants, 48 créneaux) ----------

    @Test
    void demoData_shouldGiveThreeDistinctJurorsToEveryDefense() {
        for (int seed = 0; seed < 20; seed++) {
            Demo demo = demo(seed);
            Plan plan = planner.plan(demo.defenses, demo.slots, demo.teachers);

            assertThat(plan.result().placements()).hasSize(40).allSatisfy(p -> assertThat(
                    Set.of(p.supervisorCode(), p.presidentCode(), p.rapporteurCode())).hasSize(3));
        }
    }

    @Test
    void demoData_shouldNeverViolateAnUnavailability() {
        for (int seed = 0; seed < 20; seed++) {
            Demo demo = demo(seed);
            Plan plan = planner.plan(demo.defenses, demo.slots, demo.teachers);

            assertThat(violations(plan.result().placements(), demo.teachers)).isZero();
        }
    }

    @Test
    void demoData_shouldHaveNoRoomOrTeacherConflict() {
        for (int seed = 0; seed < 20; seed++) {
            Demo demo = demo(seed);
            Plan plan = planner.plan(demo.defenses, demo.slots, demo.teachers);

            assertThat(conflicts(plan.result().placements())).isZero();
        }
    }

    @Test
    void demoData_shouldBalanceLoadWithGapOfAtMostOne() {
        for (int seed = 0; seed < 20; seed++) {
            Demo demo = demo(seed);
            Plan plan = planner.plan(demo.defenses, demo.slots, demo.teachers);

            assertThat(plan.result().loadGap()).as("graine %d", seed).isLessThanOrEqualTo(1);
        }
    }

    // ---------- Comportement ----------

    @Test
    void plan_shouldKeepProvidedJurors() {
        Plan plan = planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "PROF-03")),
                List.of(slot("S1", "A1")),
                teachers("PROF-01", "PROF-02", "PROF-03", "PROF-04"));

        assertThat(plan.composedRoles()).isZero();
        assertThat(plan.result().placements()).containsExactly(
                new Placement("1", "S1", "A1", "PROF-01", "PROF-02", "PROF-03"));
    }

    @Test
    void plan_shouldComposeOnlyTheMissingRole() {
        Plan plan = planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "")),
                List.of(slot("S1", "A1")),
                teachers("PROF-01", "PROF-02", "PROF-03"));

        assertThat(plan.composedRoles()).isEqualTo(1);
        assertThat(plan.result().placements().get(0).rapporteurCode()).isEqualTo("PROF-03");
    }

    @Test
    void plan_shouldAvoidTheSlotWhereTheSupervisorIsUnavailable() {
        Plan plan = planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "", "")),
                List.of(slot("S1", "A1"), slot("S2", "A1")),
                List.of(teacher("PROF-01", "S1"), teacher("PROF-02"), teacher("PROF-03")));

        assertThat(plan.result().placements().get(0).slotCode()).isEqualTo("S2");
    }

    @Test
    void plan_shouldPlaceTheMostConstrainedDefenseFirst() {
        // La demande 2 ne peut aller qu'en S1 : la demande 1 doit lui laisser la place.
        Plan plan = planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "PROF-03"),
                        new DefenseSpec("2", "PROF-04", "PROF-05", "PROF-06")),
                List.of(slot("S1", "A1"), slot("S2", "A1")),
                List.of(teacher("PROF-04", "S2")));

        assertThat(plan.result().placements()).extracting(Placement::slotCode).containsExactly("S2", "S1");
    }

    @Test
    void plan_shouldBacktrackToSolveTightCase() {
        Plan plan = planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "PROF-03"),
                        new DefenseSpec("2", "PROF-04", "PROF-05", "PROF-06"),
                        new DefenseSpec("3", "PROF-01", "PROF-07", "PROF-08"),
                        new DefenseSpec("4", "PROF-07", "PROF-04", "PROF-09")),
                List.of(slot("S1", "A1"), slot("S1", "A2"), slot("S2", "A1"), slot("S2", "A2")),
                List.of());

        assertThat(plan.result().placements()).hasSize(4);
        assertThat(conflicts(plan.result().placements())).isZero();
    }

    @Test
    void plan_shouldBeDeterministic() {
        Demo demo = demo(3);

        assertThat(planner.plan(demo.defenses, demo.slots, demo.teachers))
                .isEqualTo(planner.plan(demo.defenses, demo.slots, demo.teachers));
    }

    @Test
    void plan_shouldNeverMakeBalanceWorseBetweenSteps() {
        for (int seed = 0; seed < 20; seed++) {
            Demo demo = demo(seed);
            Plan plan = planner.plan(demo.defenses, demo.slots, demo.teachers);

            double previous = plan.placement().balanceScore();
            assertThat(plan.balancingPasses()).hasSize(3);
            for (Snapshot pass : plan.balancingPasses()) {
                assertThat(pass.balanceScore()).isLessThanOrEqualTo(previous);
                previous = pass.balanceScore();
            }
        }
    }

    // ---------- Cas impossibles ----------

    @Test
    void plan_whenSupervisorNeverAvailable_shouldNameTheTeacher() {
        assertThatThrownBy(() -> planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "", "")),
                List.of(slot("S1", "A1")),
                List.of(teacher("PROF-01", "S1"), teacher("PROF-02"), teacher("PROF-03"))))
                .isInstanceOf(InfeasibleScheduleException.class)
                .hasMessageContaining("PROF-01")
                .hasMessageContaining("aucun créneau disponible");
    }

    @Test
    void plan_whenNotEnoughTeachersForAJury_shouldBeInfeasible() {
        assertThatThrownBy(() -> planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "", "")),
                List.of(slot("S1", "A1")),
                teachers("PROF-01", "PROF-02")))
                .isInstanceOf(InfeasibleScheduleException.class)
                .hasMessageContaining("jury complet");
    }

    @Test
    void plan_whenFewerSlotsThanDefenses_shouldBeInfeasible() {
        assertThatThrownBy(() -> planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "PROF-03"),
                        new DefenseSpec("2", "PROF-04", "PROF-05", "PROF-06")),
                List.of(slot("S1", "A1")),
                List.of()))
                .isInstanceOf(InfeasibleScheduleException.class)
                .hasMessageContaining("Créneaux insuffisants");
    }

    @Test
    void plan_whenCollisionIsUnavoidable_shouldBeInfeasible() {
        assertThatThrownBy(() -> planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-02", "PROF-03"),
                        new DefenseSpec("2", "PROF-01", "PROF-04", "PROF-05")),
                List.of(slot("S1", "A1"), slot("S1", "A2")),
                List.of()))
                .isInstanceOf(InfeasibleScheduleException.class)
                .hasMessageContaining("Aucun planning sans conflit");
    }

    @Test
    void plan_whenJuryNotDistinct_shouldRejectInput() {
        assertThatThrownBy(() -> planner.plan(
                List.of(new DefenseSpec("1", "PROF-01", "PROF-01", "")),
                List.of(slot("S1", "A1")),
                teachers("PROF-01", "PROF-02")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("distincts");
    }

    // ---------- Outils ----------

    private record Demo(List<DefenseSpec> defenses, List<SlotSpec> slots, List<TeacherSpec> teachers) {}

    /** 3 jours x 4 horaires x 4 salles ; chaque enseignant est indisponible sur 2 horaires. */
    private static Demo demo(int seed) {
        Random random = new Random(seed);
        List<SlotSpec> slots = new ArrayList<>();
        List<String> times = new ArrayList<>();
        for (int day = 8; day <= 10; day++) {
            for (String hour : List.of("09:00", "10:00", "11:00", "14:00")) {
                String time = "2026-12-%02d_%s".formatted(day, hour);
                times.add(time);
                for (int room = 1; room <= 4; room++) {
                    slots.add(new SlotSpec(time, "SALLE-A" + room));
                }
            }
        }
        List<TeacherSpec> teachers = new ArrayList<>();
        for (int i = 1; i <= 14; i++) {
            List<String> shuffled = new ArrayList<>(times);
            Collections.shuffle(shuffled, random);
            teachers.add(new TeacherSpec("PROF-%02d".formatted(i), Set.copyOf(shuffled.subList(0, 2))));
        }
        // Encadrements répartis à peu près équitablement (3 par enseignant, 2 pour les derniers).
        List<DefenseSpec> defenses = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            defenses.add(new DefenseSpec(String.valueOf(i + 1), "PROF-%02d".formatted(i % 14 + 1), "", ""));
        }
        Collections.shuffle(defenses, random);
        return new Demo(defenses, slots, teachers);
    }

    private static int conflicts(List<Placement> placements) {
        Set<String> seen = new HashSet<>();
        int count = 0;
        for (Placement p : placements) {
            for (String key : List.of("R|" + p.slotCode() + p.roomCode(),
                    "T|" + p.slotCode() + p.supervisorCode(),
                    "T|" + p.slotCode() + p.presidentCode(),
                    "T|" + p.slotCode() + p.rapporteurCode())) {
                if (!seen.add(key)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int violations(List<Placement> placements, List<TeacherSpec> teachers) {
        int count = 0;
        for (Placement p : placements) {
            for (TeacherSpec t : teachers) {
                boolean member = t.code().equals(p.supervisorCode()) || t.code().equals(p.presidentCode())
                        || t.code().equals(p.rapporteurCode());
                if (member && t.unavailableSlotCodes().contains(p.slotCode())) {
                    count++;
                }
            }
        }
        return count;
    }

    private static SlotSpec slot(String code, String room) {
        return new SlotSpec(code, room);
    }

    private static TeacherSpec teacher(String code, String... unavailable) {
        return new TeacherSpec(code, Set.of(unavailable));
    }

    private static List<TeacherSpec> teachers(String... codes) {
        return java.util.Arrays.stream(codes).map(c -> teacher(c)).toList();
    }
}