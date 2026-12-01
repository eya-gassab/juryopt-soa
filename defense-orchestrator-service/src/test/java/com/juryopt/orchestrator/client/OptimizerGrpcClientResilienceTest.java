package com.juryopt.orchestrator.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.juryopt.optimizer.grpc.EvaluateScheduleRequest;
import com.juryopt.optimizer.grpc.EvaluateScheduleResponse;
import com.juryopt.optimizer.grpc.OptimizationProgress;
import com.juryopt.optimizer.grpc.OptimizationStage;
import com.juryopt.optimizer.grpc.OptimizeScheduleRequest;
import com.juryopt.optimizer.grpc.ProposedAssignment;
import com.juryopt.optimizer.grpc.ScheduleOptimizerGrpc;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.DefenseInput;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.OptimizationResult;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.SlotInput;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.TeacherInput;
import com.juryopt.orchestrator.dto.ProposedAssignmentDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.ExternalServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.grpc.Status;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@SpringBootTest(classes = OptimizerGrpcClientResilienceTest.TestConfig.class)
class OptimizerGrpcClientResilienceTest {

    @Configuration
    @Import({
            AopAutoConfiguration.class,
            CircuitBreakerAutoConfiguration.class,
            OptimizerGrpcClient.class
    })
    static class TestConfig {
    }

    @Autowired
    private OptimizerGrpcClient optimizerGrpcClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private ScheduleOptimizerGrpc.ScheduleOptimizerBlockingStub blockingStub;

    private final List<DefenseInput> defenses = List.of(
            new DefenseInput("1", "PROF-01", "PROF-02", "PROF-03"),
            new DefenseInput("2", "PROF-01", "PROF-04", "PROF-05")
    );

    private final List<SlotInput> slots = List.of(
            new SlotInput("2026-06-15_09:00", "SALLE-A1"),
            new SlotInput("2026-06-15_10:00", "SALLE-A1")
    );

    @BeforeEach
    void setUp() {
        circuitBreakerRegistry.circuitBreaker("optimizerGrpc").reset();
        blockingStub = mock(ScheduleOptimizerGrpc.ScheduleOptimizerBlockingStub.class);
        when(blockingStub.withDeadlineAfter(eq(5L), eq(TimeUnit.SECONDS))).thenReturn(blockingStub);
        optimizerGrpcClient.setBlockingStub(blockingStub);
    }

    @Test
    void optimizeSchedule_onSuccess_shouldApplyDeadlineAndCollectStreamSteps() {
        OptimizationProgress step1 = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.GREEDY_PLACEMENT)
                .setPassNumber(0)
                .setAssignedCount(2)
                .setConflictCount(0)
                .setBalanceScore(0.4)
                .build();
        OptimizationProgress completed = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.COMPLETED)
                .setPassNumber(3)
                .setAssignedCount(2)
                .setConflictCount(0)
                .setBalanceScore(0.4)
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("1").setSlotCode("2026-06-15_09:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-02").setRapporteurCode("PROF-03")
                        .build())
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("2").setSlotCode("2026-06-15_10:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-04").setRapporteurCode("PROF-05")
                        .build())
                .build();

        when(blockingStub.optimizeSchedule(any())).thenReturn(List.of(step1, completed).iterator());

        OptimizationResult result = optimizerGrpcClient.optimizeSchedule(defenses, slots);

        verify(blockingStub).withDeadlineAfter(5L, TimeUnit.SECONDS);
        assertThat(result.fallbackUsed()).isFalse();
        assertThat(result.steps()).hasSize(2);
        assertThat(result.assignments()).hasSize(2);
        assertThat(result.conflictCount()).isZero();
    }

    @Test
    void optimizeSchedule_onUnavailable_shouldTriggerSequentialFallback() {
        when(blockingStub.optimizeSchedule(any()))
                .thenThrow(Status.UNAVAILABLE.withDescription("Connection refused").asRuntimeException());

        OptimizationResult result = optimizerGrpcClient.optimizeSchedule(defenses, slots);

        assertThat(result.fallbackUsed()).isTrue();
        assertThat(result.assignments()).hasSize(2);
        assertThat(result.assignments().get(0).slotCode()).isEqualTo("2026-06-15_09:00");
        assertThat(result.assignments().get(1).slotCode()).isEqualTo("2026-06-15_10:00");
        assertThat(circuitBreakerRegistry.circuitBreaker("optimizerGrpc")
                .getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    void optimizeSchedule_whenStreamEndsWithoutCompleted_shouldTriggerSequentialFallback() {
        OptimizationProgress incompleteStep = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.GREEDY_PLACEMENT)
                .setPassNumber(0)
                .setAssignedCount(2)
                .setConflictCount(1)
                .setBalanceScore(0.5)
                .build();

        when(blockingStub.optimizeSchedule(any())).thenReturn(List.of(incompleteStep).iterator());

        OptimizationResult result = optimizerGrpcClient.optimizeSchedule(defenses, slots);

        assertThat(result.fallbackUsed()).isTrue();
        assertThat(result.assignments()).hasSize(2);
        assertThat(circuitBreakerRegistry.circuitBreaker("optimizerGrpc")
                .getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    void optimizeSchedule_onFailedPrecondition_shouldNotFallbackAndNotOpenCircuit() {
        when(blockingStub.optimizeSchedule(any()))
                .thenAnswer(inv -> {
                    throw Status.FAILED_PRECONDITION
                            .withDescription("Créneaux insuffisants")
                            .asRuntimeException();
                });

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> optimizerGrpcClient.optimizeSchedule(defenses, slots))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessageContaining("Créneaux insuffisants");
        }

        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("optimizerGrpc");
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(cb.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void evaluateSchedule_onDeadlineExceeded_shouldThrow503WithoutFakeValidResult() {
        when(blockingStub.evaluateSchedule(any()))
                .thenThrow(Status.DEADLINE_EXCEEDED.withDescription("Deadline exceeded").asRuntimeException());

        List<ProposedAssignmentDto> assignments = List.of(
                new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03")
        );

        assertThatThrownBy(() -> optimizerGrpcClient.evaluateSchedule(assignments))
                .isInstanceOf(ExternalServiceUnavailableException.class);
    }

    // ---------- Nouveaux tests O5 ----------

    @Test
    void optimizeScheduleWithTeachers_shouldSendTeachersAndConvertNullRolesToEmptyStrings() {
        List<DefenseInput> incompleteDefenses = List.of(
                new DefenseInput("1", "PROF-01", null, null)
        );
        List<SlotInput> oneSlot = List.of(new SlotInput("2026-12-08_10:00", "SALLE-A1"));
        List<TeacherInput> teachers = List.of(
                new TeacherInput("PROF-01", List.of("2026-12-08_09:00")),
                new TeacherInput("PROF-02", List.of())
        );

        OptimizationProgress completed = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.COMPLETED)
                .setPassNumber(0)
                .setAssignedCount(1)
                .setConflictCount(0)
                .setBalanceScore(0.0)
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("1").setSlotCode("2026-12-08_10:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-02").setRapporteurCode("PROF-03")
                        .build())
                .build();
        when(blockingStub.optimizeSchedule(any())).thenReturn(List.of(completed).iterator());

        OptimizationResult result = optimizerGrpcClient.optimizeSchedule(incompleteDefenses, oneSlot, teachers);

        ArgumentCaptor<OptimizeScheduleRequest> captor = ArgumentCaptor.forClass(OptimizeScheduleRequest.class);
        verify(blockingStub).optimizeSchedule(captor.capture());

        OptimizeScheduleRequest sent = captor.getValue();
        assertThat(sent.getDefenses(0).getPresidentCode()).isEmpty();
        assertThat(sent.getDefenses(0).getRapporteurCode()).isEmpty();
        assertThat(sent.getTeachersCount()).isEqualTo(2);
        assertThat(sent.getTeachers(0).getCode()).isEqualTo("PROF-01");
        assertThat(sent.getTeachers(0).getUnavailableSlotCodesList()).containsExactly("2026-12-08_09:00");
        assertThat(result.fallbackUsed()).isFalse();
    }

    @Test
    void optimizeScheduleWithTeachers_onUnavailable_shouldTriggerFallbackIgnoringNullAndBlankRoles() {
        List<DefenseInput> incompleteDefenses = List.of(
                new DefenseInput("1", "PROF-01", null, ""),
                new DefenseInput("2", "PROF-02", "", null)
        );
        List<SlotInput> sameTimeSlots = List.of(
                new SlotInput("2026-12-08_09:00", "SALLE-A1"),
                new SlotInput("2026-12-08_09:00", "SALLE-A2")
        );
        when(blockingStub.optimizeSchedule(any()))
                .thenThrow(Status.UNAVAILABLE.withDescription("Optimizer down").asRuntimeException());

        OptimizationResult result = optimizerGrpcClient.optimizeSchedule(
                incompleteDefenses, sameTimeSlots, List.of()
        );

        assertThat(result.fallbackUsed()).isTrue();
        assertThat(result.assignedCount()).isEqualTo(2);
        assertThat(result.conflictCount()).isZero();
        assertThat(result.balanceScore()).isEqualTo(0.0);
        assertThat(circuitBreakerRegistry.circuitBreaker("optimizerGrpc")
                .getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    void evaluateSchedule_withNullRoleCodes_shouldConvertNullToEmptyString() {
        when(blockingStub.evaluateSchedule(any())).thenReturn(EvaluateScheduleResponse.getDefaultInstance());

        List<ProposedAssignmentDto> assignments = List.of(
                new ProposedAssignmentDto("1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", null, null)
        );

        optimizerGrpcClient.evaluateSchedule(assignments);

        ArgumentCaptor<EvaluateScheduleRequest> captor = ArgumentCaptor.forClass(EvaluateScheduleRequest.class);
        verify(blockingStub).evaluateSchedule(captor.capture());
        assertThat(captor.getValue().getAssignments(0).getPresidentCode()).isEmpty();
        assertThat(captor.getValue().getAssignments(0).getRapporteurCode()).isEmpty();
    }

    // ---------- Nouveaux tests replanification stable ----------

    @Test
    void optimizeSchedule_withPreferredFieldsAndNulls_shouldSendPreferencesAndConvertNullToEmpty() {
        List<DefenseInput> inputs = List.of(
                new DefenseInput("1", "PROF-01", "", "", "2026-12-08_09:00", "SALLE-A1", "PROF-02", null)
        );
        List<SlotInput> oneSlot = List.of(new SlotInput("2026-12-08_09:00", "SALLE-A1"));

        OptimizationProgress completed = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.COMPLETED)
                .setAssignedCount(1)
                .setConflictCount(0)
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("1").setSlotCode("2026-12-08_09:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-02").setRapporteurCode("PROF-03")
                        .build())
                .build();
        when(blockingStub.optimizeSchedule(any())).thenReturn(List.of(completed).iterator());

        optimizerGrpcClient.optimizeSchedule(inputs, oneSlot, List.of());

        ArgumentCaptor<OptimizeScheduleRequest> captor = ArgumentCaptor.forClass(OptimizeScheduleRequest.class);
        verify(blockingStub).optimizeSchedule(captor.capture());

        var sentDefense = captor.getValue().getDefenses(0);
        assertThat(sentDefense.getPreferredSlotCode()).isEqualTo("2026-12-08_09:00");
        assertThat(sentDefense.getPreferredRoomCode()).isEqualTo("SALLE-A1");
        assertThat(sentDefense.getPreferredPresidentCode()).isEqualTo("PROF-02");
        assertThat(sentDefense.getPreferredRapporteurCode()).isEmpty();
    }

    @Test
    void optimizeSchedule_withFourArgDefenseInput_shouldSendEmptyPreferences() {
        OptimizationProgress completed = OptimizationProgress.newBuilder()
                .setStage(OptimizationStage.COMPLETED)
                .setAssignedCount(2)
                .setConflictCount(0)
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("1").setSlotCode("2026-06-15_09:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-02").setRapporteurCode("PROF-03")
                        .build())
                .addAssignments(ProposedAssignment.newBuilder()
                        .setRequestId("2").setSlotCode("2026-06-15_10:00").setRoomCode("SALLE-A1")
                        .setSupervisorCode("PROF-01").setPresidentCode("PROF-04").setRapporteurCode("PROF-05")
                        .build())
                .build();
        when(blockingStub.optimizeSchedule(any())).thenReturn(List.of(completed).iterator());

        optimizerGrpcClient.optimizeSchedule(defenses, slots, List.of());

        ArgumentCaptor<OptimizeScheduleRequest> captor = ArgumentCaptor.forClass(OptimizeScheduleRequest.class);
        verify(blockingStub).optimizeSchedule(captor.capture());

        var sentDefense = captor.getValue().getDefenses(0);
        assertThat(sentDefense.getPreferredSlotCode()).isEmpty();
        assertThat(sentDefense.getPreferredRoomCode()).isEmpty();
        assertThat(sentDefense.getPreferredPresidentCode()).isEmpty();
        assertThat(sentDefense.getPreferredRapporteurCode()).isEmpty();
    }
}