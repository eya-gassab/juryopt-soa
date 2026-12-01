package com.juryopt.optimizer.grpc;

import com.juryopt.optimizer.domain.OptimizationRun;
import com.juryopt.optimizer.engine.ConflictEvaluator;
import com.juryopt.optimizer.engine.JuryPlanner;
import com.juryopt.optimizer.engine.JuryPlanner.DefenseSpec;
import com.juryopt.optimizer.engine.JuryPlanner.Plan;
import com.juryopt.optimizer.engine.JuryPlanner.Placement;
import com.juryopt.optimizer.engine.JuryPlanner.Previous;
import com.juryopt.optimizer.engine.JuryPlanner.SlotSpec;
import com.juryopt.optimizer.engine.JuryPlanner.Snapshot;
import com.juryopt.optimizer.engine.JuryPlanner.TeacherSpec;
import com.juryopt.optimizer.repository.OptimizationRunRepository;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import net.devh.boot.grpc.server.service.GrpcService;

/**
 * Exposition gRPC du moteur d'optimisation (port 9090).
 */
@GrpcService
public class ScheduleOptimizerGrpcService extends ScheduleOptimizerGrpc.ScheduleOptimizerImplBase {

    private final ConflictEvaluator conflictEvaluator;
    private final JuryPlanner planner;
    private final OptimizationRunRepository runRepository;

    public ScheduleOptimizerGrpcService(OptimizationRunRepository runRepository) {
        this.conflictEvaluator = new ConflictEvaluator();
        this.planner = new JuryPlanner();
        this.runRepository = runRepository;
    }

    /**
     * RPC Unaire : détecte les conflits d'un planning proposé.
     */
    @Override
    public void evaluateSchedule(
            EvaluateScheduleRequest request,
            StreamObserver<EvaluateScheduleResponse> responseObserver) {

        if (request.getAssignmentsList().isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("La liste des affectations ne peut pas être vide.")
                    .asRuntimeException());
            return;
        }

        try {
            List<Conflict> conflicts = conflictEvaluator.evaluate(request.getAssignmentsList());

            EvaluateScheduleResponse response = EvaluateScheduleResponse.newBuilder()
                    .addAllConflicts(conflicts)
                    .build();

            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Erreur lors de l'évaluation du planning : " + e.getMessage())
                    .asRuntimeException());
        }
    }

    /**
     * RPC Streaming serveur : compose les jurys manquants, optimise le planning
     * en diffusant chaque étape et archive le résumé dans optimizer_db.
     */
    @Override
    public void optimizeSchedule(
            OptimizeScheduleRequest request,
            StreamObserver<OptimizationProgress> responseObserver) {

        if (request.getDefensesList().isEmpty() || request.getSlotsList().isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Les listes de soutenances et de créneaux sont obligatoires.")
                    .asRuntimeException());
            return;
        }

        if (request.getSlotsCount() < request.getDefensesCount()) {
            responseObserver.onError(Status.FAILED_PRECONDITION
                    .withDescription("Créneaux insuffisants : " + request.getSlotsCount()
                            + " disponibles pour " + request.getDefensesCount() + " soutenances.")
                    .asRuntimeException());
            return;
        }

        try {
            List<DefenseSpec> defenses = request.getDefensesList().stream()
                    .map(this::toDefenseSpec)
                    .toList();

            List<SlotSpec> slots = request.getSlotsList().stream()
                    .map(s -> new SlotSpec(s.getSlotCode(), s.getRoomCode()))
                    .toList();

            List<TeacherSpec> teachers = request.getTeachersList().stream()
                    .map(t -> new TeacherSpec(
                            t.getCode(),
                            new HashSet<>(t.getUnavailableSlotCodesList())))
                    .toList();

            Plan plan = planner.plan(defenses, slots, teachers);

            if (plan.composedRoles() > 0) {
                responseObserver.onNext(OptimizationProgress.newBuilder()
                        .setStage(OptimizationStage.JURY_COMPOSITION)
                        .setPassNumber(0)
                        .setAssignedCount(0)
                        .setConflictCount(0)
                        .setBalanceScore(0.0)
                        .build());
            }

            Snapshot placementSnapshot = plan.placement();
            List<ProposedAssignment> placementAssignments = toProposedAssignments(placementSnapshot.placements());
            int initialConflicts = conflictEvaluator.evaluate(placementAssignments).size();
            responseObserver.onNext(OptimizationProgress.newBuilder()
                    .setStage(OptimizationStage.GREEDY_PLACEMENT)
                    .setPassNumber(0)
                    .setAssignedCount(placementAssignments.size())
                    .setConflictCount(initialConflicts)
                    .setBalanceScore(placementSnapshot.balanceScore())
                    .build());

            List<Snapshot> balancingPasses = plan.balancingPasses();
            for (int i = 0; i < balancingPasses.size(); i++) {
                Snapshot passSnapshot = balancingPasses.get(i);
                List<ProposedAssignment> passAssignments = toProposedAssignments(passSnapshot.placements());
                int passConflicts = conflictEvaluator.evaluate(passAssignments).size();
                responseObserver.onNext(OptimizationProgress.newBuilder()
                        .setStage(OptimizationStage.LOAD_BALANCING_PASS)
                        .setPassNumber(i + 1)
                        .setAssignedCount(passAssignments.size())
                        .setConflictCount(passConflicts)
                        .setBalanceScore(passSnapshot.balanceScore())
                        .build());
            }

            Snapshot finalSnapshot = plan.result();
            List<ProposedAssignment> finalAssignments = toProposedAssignments(finalSnapshot.placements());
            int finalConflicts = conflictEvaluator.evaluate(finalAssignments).size();
            responseObserver.onNext(OptimizationProgress.newBuilder()
                    .setStage(OptimizationStage.COMPLETED)
                    .setPassNumber(0)
                    .setAssignedCount(finalAssignments.size())
                    .setConflictCount(finalConflicts)
                    .setBalanceScore(finalSnapshot.balanceScore())
                    .addAllAssignments(finalAssignments)
                    .build());

            runRepository.save(new OptimizationRun(
                    request.getDefensesCount(),
                    finalAssignments.size(),
                    initialConflicts,
                    finalConflicts,
                    finalSnapshot.balanceScore(),
                    LocalDateTime.now()
            ));

            responseObserver.onCompleted();
        } catch (JuryPlanner.InfeasibleScheduleException e) {
            responseObserver.onError(Status.FAILED_PRECONDITION
                    .withDescription(e.getMessage())
                    .asRuntimeException());
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription(e.getMessage())
                    .asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Erreur lors de l'optimisation : " + e.getMessage())
                    .asRuntimeException());
        }
    }

    private DefenseSpec toDefenseSpec(DefenseItem item) {
        Previous previous = !item.getPreferredSlotCode().isBlank() && !item.getPreferredRoomCode().isBlank()
                ? new Previous(
                item.getPreferredSlotCode(),
                item.getPreferredRoomCode(),
                item.getPreferredPresidentCode(),
                item.getPreferredRapporteurCode())
                : null;
        return new DefenseSpec(
                item.getRequestId(),
                item.getSupervisorCode(),
                item.getPresidentCode(),
                item.getRapporteurCode(),
                previous);
    }

    private List<ProposedAssignment> toProposedAssignments(List<Placement> placements) {
        return placements.stream()
                .map(p -> ProposedAssignment.newBuilder()
                        .setRequestId(p.requestId())
                        .setSlotCode(p.slotCode())
                        .setRoomCode(p.roomCode())
                        .setSupervisorCode(p.supervisorCode())
                        .setPresidentCode(p.presidentCode())
                        .setRapporteurCode(p.rapporteurCode())
                        .build())
                .toList();
    }
}