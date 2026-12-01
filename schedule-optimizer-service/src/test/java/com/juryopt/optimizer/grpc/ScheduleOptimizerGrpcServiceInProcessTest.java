package com.juryopt.optimizer.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.juryopt.optimizer.domain.OptimizationRun;
import com.juryopt.optimizer.repository.OptimizationRunRepository;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScheduleOptimizerGrpcServiceInProcessTest {

    @Mock
    private OptimizationRunRepository runRepository;

    private Server server;
    private ManagedChannel channel;
    private ScheduleOptimizerGrpc.ScheduleOptimizerBlockingStub blockingStub;

    @BeforeEach
    void setUp() throws IOException {
        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new ScheduleOptimizerGrpcService(runRepository))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .build();
        blockingStub = ScheduleOptimizerGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        if (server != null) {
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void evaluateSchedule_withConflicts_shouldReturnRoomAndTeacherConflicts() {
        EvaluateScheduleRequest request = EvaluateScheduleRequest.newBuilder()
                .addAssignments(assignment("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
                .addAssignments(assignment("2", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-04", "PROF-05"))
                .build();

        EvaluateScheduleResponse response = blockingStub.evaluateSchedule(request);

        assertThat(response.getConflictsList())
                .hasSize(2)
                .extracting(Conflict::getType, Conflict::getResourceCode)
                .containsExactlyInAnyOrder(
                        tuple(ConflictType.ROOM_DOUBLE_BOOKING, "SALLE-A1"),
                        tuple(ConflictType.TEACHER_DOUBLE_BOOKING, "PROF-01")
                );
    }

    @Test
    void evaluateSchedule_withoutConflicts_shouldReturnEmptyList() {
        EvaluateScheduleRequest request = EvaluateScheduleRequest.newBuilder()
                .addAssignments(assignment("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
                .addAssignments(assignment("2", "2026-06-15_10:00", "SALLE-A1", "PROF-01", "PROF-04", "PROF-05"))
                .build();

        EvaluateScheduleResponse response = blockingStub.evaluateSchedule(request);

        assertThat(response.getConflictsList()).isEmpty();
    }

    @Test
    void evaluateSchedule_withEmptyAssignments_shouldReturnInvalidArgument() {
        EvaluateScheduleRequest request = EvaluateScheduleRequest.newBuilder().build();

        assertThatThrownBy(() -> blockingStub.evaluateSchedule(request))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void optimizeSchedule_shouldStreamFiveStagesAndPersistRun() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "PROF-02", "PROF-03"))
                .addDefenses(defense("2", "PROF-04", "PROF-05", "PROF-06"))
                .addDefenses(defense("3", "PROF-01", "PROF-07", "PROF-08"))
                .addDefenses(defense("4", "PROF-07", "PROF-04", "PROF-09"))
                .addSlots(slot("2026-06-15_09:00", "SALLE-A1"))
                .addSlots(slot("2026-06-15_09:00", "SALLE-A2"))
                .addSlots(slot("2026-06-15_10:00", "SALLE-A1"))
                .addSlots(slot("2026-06-15_10:00", "SALLE-A2"))
                .build();

        List<OptimizationProgress> progressEvents = new ArrayList<>();
        Iterator<OptimizationProgress> stream = blockingStub.optimizeSchedule(request);
        while (stream.hasNext()) {
            progressEvents.add(stream.next());
        }

        assertThat(progressEvents)
                .hasSize(5)
                .extracting(OptimizationProgress::getStage)
                .containsExactly(
                        OptimizationStage.GREEDY_PLACEMENT,
                        OptimizationStage.LOAD_BALANCING_PASS,
                        OptimizationStage.LOAD_BALANCING_PASS,
                        OptimizationStage.LOAD_BALANCING_PASS,
                        OptimizationStage.COMPLETED
                );

        OptimizationProgress completed = progressEvents.get(4);
        assertThat(completed.getAssignedCount()).isEqualTo(4);
        assertThat(completed.getConflictCount()).isZero();
        assertThat(completed.getAssignmentsList()).hasSize(4);

        ArgumentCaptor<OptimizationRun> captor = ArgumentCaptor.forClass(OptimizationRun.class);
        verify(runRepository).save(captor.capture());
        OptimizationRun saved = captor.getValue();
        assertThat(saved.getRequestCount()).isEqualTo(4);
        assertThat(saved.getAssignedCount()).isEqualTo(4);
        assertThat(saved.getInitialConflicts()).isZero();
        assertThat(saved.getFinalConflicts()).isZero();
        assertThat(saved.getExecutedAt()).isNotNull();
    }

    @Test
    void optimizeSchedule_withEmptyDefensesOrSlots_shouldReturnInvalidArgument() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addSlots(slot("2026-06-15_09:00", "SALLE-A1"))
                .build();

        assertThatThrownBy(() -> {
            Iterator<OptimizationProgress> stream = blockingStub.optimizeSchedule(request);
            while (stream.hasNext()) {
                stream.next();
            }
        })
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);

        verifyNoInteractions(runRepository);
    }

    @Test
    void optimizeSchedule_withInsufficientSlots_shouldReturnFailedPrecondition() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "PROF-02", "PROF-03"))
                .addDefenses(defense("2", "PROF-04", "PROF-05", "PROF-06"))
                .addSlots(slot("2026-06-15_09:00", "SALLE-A1"))
                .build();

        assertThatThrownBy(() -> {
            Iterator<OptimizationProgress> stream = blockingStub.optimizeSchedule(request);
            while (stream.hasNext()) {
                stream.next();
            }
        })
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.FAILED_PRECONDITION);

        verifyNoInteractions(runRepository);
    }

    // ---------- Nouveaux tests JuryPlanner via gRPC ----------

    @Test
    void optimizeSchedule_withMissingRoles_shouldEmitJuryCompositionStageFirstAndComposeCompleteJuries() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "", ""))
                .addDefenses(defense("2", "PROF-02", "", ""))
                .addDefenses(defense("3", "PROF-03", "", ""))
                .addDefenses(defense("4", "PROF-04", "", ""))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A2"))
                .addSlots(slot("2026-12-08_10:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_10:00", "SALLE-A2"))
                .addTeachers(teacher("PROF-01"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .addTeachers(teacher("PROF-04"))
                .addTeachers(teacher("PROF-05"))
                .addTeachers(teacher("PROF-06"))
                .build();

        List<OptimizationProgress> progressEvents = collectProgress(request);

        assertThat(progressEvents)
                .hasSize(6)
                .extracting(OptimizationProgress::getStage, OptimizationProgress::getPassNumber)
                .containsExactly(
                        tuple(OptimizationStage.JURY_COMPOSITION, 0),
                        tuple(OptimizationStage.GREEDY_PLACEMENT, 0),
                        tuple(OptimizationStage.LOAD_BALANCING_PASS, 1),
                        tuple(OptimizationStage.LOAD_BALANCING_PASS, 2),
                        tuple(OptimizationStage.LOAD_BALANCING_PASS, 3),
                        tuple(OptimizationStage.COMPLETED, 0)
                );

        assertThat(progressEvents.get(0).getAssignedCount()).isZero();
        assertThat(progressEvents.get(0).getAssignmentsList()).isEmpty();

        OptimizationProgress completed = progressEvents.get(5);
        assertThat(completed.getAssignedCount()).isEqualTo(4);
        assertThat(completed.getConflictCount()).isZero();
        assertThat(completed.getAssignmentsList()).hasSize(4);

        for (ProposedAssignment a : completed.getAssignmentsList()) {
            assertThat(a.getSupervisorCode()).isNotBlank();
            assertThat(a.getPresidentCode()).isNotBlank();
            assertThat(a.getRapporteurCode()).isNotBlank();
            assertThat(Set.of(a.getSupervisorCode(), a.getPresidentCode(), a.getRapporteurCode()))
                    .hasSize(3);
        }

        ArgumentCaptor<OptimizationRun> captor = ArgumentCaptor.forClass(OptimizationRun.class);
        verify(runRepository).save(captor.capture());
        assertThat(captor.getValue().getInitialConflicts()).isZero();
        assertThat(captor.getValue().getFinalConflicts()).isZero();
    }

    @Test
    void optimizeSchedule_withTeacherUnavailability_shouldRespectUnavailabilityForAllRoles() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "", ""))
                .addDefenses(defense("2", "PROF-02", "", ""))
                .addDefenses(defense("3", "PROF-03", "", ""))
                .addDefenses(defense("4", "PROF-04", "", ""))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A2"))
                .addSlots(slot("2026-12-08_10:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_10:00", "SALLE-A2"))
                .addTeachers(teacher("PROF-01", "2026-12-08_09:00"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .addTeachers(teacher("PROF-04"))
                .addTeachers(teacher("PROF-05"))
                .addTeachers(teacher("PROF-06"))
                .addTeachers(teacher("PROF-07"))
                .build();

        List<OptimizationProgress> progressEvents = collectProgress(request);
        OptimizationProgress completed = progressEvents.get(progressEvents.size() - 1);

        assertThat(completed.getConflictCount()).isZero();
        assertThat(completed.getAssignmentsList()).hasSize(4);

        ProposedAssignment defense1 = completed.getAssignmentsList().stream()
                .filter(a -> "1".equals(a.getRequestId()))
                .findFirst()
                .orElseThrow();
        assertThat(defense1.getSlotCode()).isEqualTo("2026-12-08_10:00");

        assertThat(completed.getAssignmentsList())
                .filteredOn(a -> "2026-12-08_09:00".equals(a.getSlotCode()))
                .allSatisfy(a -> {
                    assertThat(a.getSupervisorCode()).isNotEqualTo("PROF-01");
                    assertThat(a.getPresidentCode()).isNotEqualTo("PROF-01");
                    assertThat(a.getRapporteurCode()).isNotEqualTo("PROF-01");
                });
    }

    @Test
    void optimizeSchedule_whenTeacherUnavailableOnAllSlots_shouldReturnFailedPreconditionMentioningTeacher() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "", ""))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_10:00", "SALLE-A1"))
                .addTeachers(teacher("PROF-01", "2026-12-08_09:00", "2026-12-08_10:00"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .build();

        assertThatThrownBy(() -> collectProgress(request))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> {
                    StatusRuntimeException sre = (StatusRuntimeException) ex;
                    assertThat(sre.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
                    assertThat(sre.getStatus().getDescription()).contains("PROF-01");
                });

        verifyNoInteractions(runRepository);
    }

    @Test
    void optimizeSchedule_withPartialJury_shouldPreserveFixedPresidentAndComposeRapporteur() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "PROF-02", ""))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addTeachers(teacher("PROF-01"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .build();

        List<OptimizationProgress> progressEvents = collectProgress(request);

        assertThat(progressEvents.get(0).getStage()).isEqualTo(OptimizationStage.JURY_COMPOSITION);
        OptimizationProgress completed = progressEvents.get(progressEvents.size() - 1);
        assertThat(completed.getAssignmentsList())
                .hasSize(1)
                .extracting(
                        ProposedAssignment::getSupervisorCode,
                        ProposedAssignment::getPresidentCode,
                        ProposedAssignment::getRapporteurCode)
                .containsExactly(tuple("PROF-01", "PROF-02", "PROF-03"));
    }

    @Test
    void optimizeSchedule_withAllRolesFixed_shouldSkipJuryCompositionStageAndPreserveJuries() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "PROF-02", "PROF-03"))
                .addDefenses(defense("2", "PROF-04", "PROF-05", "PROF-06"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A2"))
                .addTeachers(teacher("PROF-01"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .addTeachers(teacher("PROF-04"))
                .addTeachers(teacher("PROF-05"))
                .addTeachers(teacher("PROF-06"))
                .addTeachers(teacher("PROF-07"))
                .build();

        List<OptimizationProgress> progressEvents = collectProgress(request);

        assertThat(progressEvents)
                .hasSize(5)
                .extracting(OptimizationProgress::getStage)
                .doesNotContain(OptimizationStage.JURY_COMPOSITION);

        OptimizationProgress completed = progressEvents.get(4);
        assertThat(completed.getAssignmentsList())
                .extracting(
                        ProposedAssignment::getRequestId,
                        ProposedAssignment::getSupervisorCode,
                        ProposedAssignment::getPresidentCode,
                        ProposedAssignment::getRapporteurCode)
                .containsExactlyInAnyOrder(
                        tuple("1", "PROF-01", "PROF-02", "PROF-03"),
                        tuple("2", "PROF-04", "PROF-05", "PROF-06")
                );
    }

    @Test
    void optimizeSchedule_withMissingSupervisor_shouldReturnInvalidArgument() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "", "PROF-02", "PROF-03"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .build();

        assertThatThrownBy(() -> collectProgress(request))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);

        verifyNoInteractions(runRepository);
    }

    @Test
    void optimizeSchedule_withDuplicateJuryMember_shouldReturnInvalidArgument() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "PROF-01", "PROF-03"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .build();

        assertThatThrownBy(() -> collectProgress(request))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.INVALID_ARGUMENT);

        verifyNoInteractions(runRepository);
    }

    @Test
    void optimizeSchedule_whenSameSupervisorHasTwoDefensesOnSingleSlot_shouldReturnFailedPrecondition() {
        OptimizeScheduleRequest request = OptimizeScheduleRequest.newBuilder()
                .addDefenses(defense("1", "PROF-01", "", ""))
                .addDefenses(defense("2", "PROF-01", "", ""))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A1"))
                .addSlots(slot("2026-12-08_09:00", "SALLE-A2"))
                .addTeachers(teacher("PROF-01"))
                .addTeachers(teacher("PROF-02"))
                .addTeachers(teacher("PROF-03"))
                .addTeachers(teacher("PROF-04"))
                .addTeachers(teacher("PROF-05"))
                .addTeachers(teacher("PROF-06"))
                .build();

        assertThatThrownBy(() -> collectProgress(request))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.FAILED_PRECONDITION);

        verifyNoInteractions(runRepository);
    }

    private List<OptimizationProgress> collectProgress(OptimizeScheduleRequest request) {
        List<OptimizationProgress> progressEvents = new ArrayList<>();
        Iterator<OptimizationProgress> stream = blockingStub.optimizeSchedule(request);
        while (stream.hasNext()) {
            progressEvents.add(stream.next());
        }
        return progressEvents;
    }

    private ProposedAssignment assignment(String id, String slot, String room,
                                          String sup, String pres, String rap) {
        return ProposedAssignment.newBuilder()
                .setRequestId(id)
                .setSlotCode(slot)
                .setRoomCode(room)
                .setSupervisorCode(sup)
                .setPresidentCode(pres)
                .setRapporteurCode(rap)
                .build();
    }

    private DefenseItem defense(String id, String sup, String pres, String rap) {
        return DefenseItem.newBuilder()
                .setRequestId(id)
                .setSupervisorCode(sup)
                .setPresidentCode(pres)
                .setRapporteurCode(rap)
                .build();
    }

    private SlotItem slot(String slotCode, String roomCode) {
        return SlotItem.newBuilder()
                .setSlotCode(slotCode)
                .setRoomCode(roomCode)
                .build();
    }

    private TeacherItem teacher(String code, String... unavailableSlots) {
        TeacherItem.Builder builder = TeacherItem.newBuilder().setCode(code);
        for (String slot : unavailableSlots) {
            builder.addUnavailableSlotCodes(slot);
        }
        return builder.build();
    }
}