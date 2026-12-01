package com.juryopt.orchestrator.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.juryopt.orchestrator.client.OptimizerGrpcClient;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.DefenseInput;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.OptimizationResult;
import com.juryopt.orchestrator.client.OptimizerGrpcClient.TeacherInput;
import com.juryopt.orchestrator.client.RegistrarSoapClient;
import com.juryopt.orchestrator.client.RegistrarSoapClient.RegistrationResult;
import com.juryopt.orchestrator.domain.DefenseRequest;
import com.juryopt.orchestrator.domain.DefenseSchedule;
import com.juryopt.orchestrator.domain.DefenseSlot;
import com.juryopt.orchestrator.domain.DefenseStatus;
import com.juryopt.orchestrator.domain.ScheduleStatus;
import com.juryopt.orchestrator.domain.Teacher;
import com.juryopt.orchestrator.domain.TeacherUnavailability;
import com.juryopt.orchestrator.dto.MoveDto;
import com.juryopt.orchestrator.dto.OptimizationRunResponseDto;
import com.juryopt.orchestrator.dto.ProposedAssignmentDto;
import com.juryopt.orchestrator.dto.SchedulePublicationResponseDto;
import com.juryopt.orchestrator.exception.BusinessRuleException;
import com.juryopt.orchestrator.exception.DuplicateRegistrationFaultException;
import com.juryopt.orchestrator.exception.ExternalServiceUnavailableException;
import com.juryopt.orchestrator.repository.DefenseRequestRepository;
import com.juryopt.orchestrator.repository.DefenseScheduleRepository;
import com.juryopt.orchestrator.repository.DefenseSlotRepository;
import com.juryopt.orchestrator.repository.TeacherRepository;
import com.juryopt.orchestrator.repository.TeacherUnavailabilityRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ScheduleWorkflowServiceTest {

    @Mock
    private DefenseRequestRepository defenseRepository;

    @Mock
    private DefenseSlotRepository slotRepository;

    @Mock
    private DefenseScheduleRepository scheduleRepository;

    @Mock
    private TeacherRepository teacherRepository;

    @Mock
    private TeacherUnavailabilityRepository teacherUnavailabilityRepository;

    @Mock
    private SchedulePersistenceService persistenceService;

    @Mock
    private OptimizerGrpcClient optimizerGrpcClient;

    @Mock
    private RegistrarSoapClient registrarSoapClient;

    @InjectMocks
    private ScheduleWorkflowService workflowService;

    @Test
    void runOptimization_whenFallbackUsed_shouldPersistUnoptimizedFallbackStatus() {
        DefenseRequest defense = buildDefense(1L, "ETU-2026-001", DefenseStatus.ELIGIBLE, "CLR-11111111");
        DefenseSlot slot = new DefenseSlot("2026-06-15_09:00", "SALLE-A1", true);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(defense));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot));

        OptimizationResult fallbackResult = new OptimizationResult(
                true, 1, 0, 0.0, List.of(),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(fallbackResult);

        DefenseSchedule savedSchedule = buildSchedule(10L, ScheduleStatus.UNOPTIMIZED_FALLBACK, 1, 0);
        when(persistenceService.saveOptimizationResult(
                any(), any(), eq(ScheduleStatus.UNOPTIMIZED_FALLBACK), anyInt(), anyInt(), anyDouble()))
                .thenReturn(savedSchedule);

        OptimizationRunResponseDto response = workflowService.runOptimization();

        assertThat(response.status()).isEqualTo(ScheduleStatus.UNOPTIMIZED_FALLBACK);
        assertThat(response.fallbackUsed()).isTrue();
    }

    @Test
    void runOptimization_whenOnlyProvisionalDefensesExist_shouldThrow422() {
        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> workflowService.runOptimization())
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("PROVISIONAL_PENDING_CLEARANCE");

        verifyNoInteractions(optimizerGrpcClient);
    }

    @Test
    void publishSchedule_shouldRejectUnoptimizedFallbackSchedule() {
        DefenseSchedule fallback = buildSchedule(2L, ScheduleStatus.UNOPTIMIZED_FALLBACK, 2, 0);
        when(scheduleRepository.findById(2L)).thenReturn(Optional.of(fallback));

        assertThatThrownBy(() -> workflowService.publishSchedule(2L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("UNOPTIMIZED_FALLBACK");

        verifyNoInteractions(registrarSoapClient);
    }

    @Test
    void publishSchedule_shouldRejectDraftWithConflicts() {
        DefenseSchedule conflicted = buildSchedule(3L, ScheduleStatus.DRAFT, 2, 1);
        when(scheduleRepository.findById(3L)).thenReturn(Optional.of(conflicted));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(conflicted));

        assertThatThrownBy(() -> workflowService.publishSchedule(3L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("conflit");

        verifyNoInteractions(registrarSoapClient);
    }

    @Test
    void publishSchedule_shouldRejectOlderDraftSchedule() {
        DefenseSchedule older = buildSchedule(1L, ScheduleStatus.DRAFT, 2, 0);
        DefenseSchedule latest = buildSchedule(2L, ScheduleStatus.DRAFT, 2, 0);
        when(scheduleRepository.findById(1L)).thenReturn(Optional.of(older));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(latest));

        assertThatThrownBy(() -> workflowService.publishSchedule(1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("dernier planning");

        verifyNoInteractions(registrarSoapClient);
    }

    @Test
    void publishSchedule_shouldAcceptMatchingDuplicateFaultAndMarkSchedulePublished() {
        DefenseSchedule draft = buildSchedule(4L, ScheduleStatus.DRAFT, 2, 0);
        DefenseRequest d1 = buildScheduledDefense(1L, "ETU-2026-001", "CLR-11111111");
        DefenseRequest d2 = buildScheduledDefense(2L, "ETU-2026-002", "CLR-22222222");

        when(scheduleRepository.findById(4L)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(draft));
        when(defenseRepository.findByStatusOrderByIdAsc(DefenseStatus.SCHEDULED)).thenReturn(List.of(d1, d2));

        when(registrarSoapClient.registerOfficialDefense(eq("ETU-2026-001"), any(), any(), any(), any()))
                .thenThrow(new DuplicateRegistrationFaultException("ETU-2026-001", "REG-2026-0001", "Déjà enregistrée"));
        when(registrarSoapClient.registerOfficialDefense(eq("ETU-2026-002"), any(), any(), any(), any()))
                .thenReturn(new RegistrationResult("REG-2026-0002", "2026-11-26T21:00:00"));
        stubMarkPublishedAndReserveSlot();

        SchedulePublicationResponseDto result = workflowService.publishSchedule(4L);

        assertThat(result.scheduleStatus()).isEqualTo(ScheduleStatus.PUBLISHED);
        assertThat(result.publishedCount()).isEqualTo(2);
        assertThat(d1.getRegistryCode()).isEqualTo("REG-2026-0001");
        assertThat(d1.getStatus()).isEqualTo(DefenseStatus.PUBLISHED);
        assertThat(d2.getRegistryCode()).isEqualTo("REG-2026-0002");
        assertThat(d2.getStatus()).isEqualTo(DefenseStatus.PUBLISHED);
        verify(persistenceService).markDefensePublishedAndReserveSlot(d1, "REG-2026-0001");
        verify(persistenceService).markDefensePublishedAndReserveSlot(d2, "REG-2026-0002");
        verify(scheduleRepository).save(draft);
    }

    @Test
    void publishSchedule_whenSoapFailsMidway_shouldPersistAndReserveFirstOnlyAndKeepScheduleDraft() {
        DefenseSchedule draft = buildSchedule(5L, ScheduleStatus.DRAFT, 2, 0);
        DefenseRequest d1 = buildScheduledDefense(1L, "ETU-2026-001", "CLR-11111111");
        DefenseRequest d2 = buildScheduledDefense(2L, "ETU-2026-002", "CLR-22222222");

        when(scheduleRepository.findById(5L)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(draft));
        when(defenseRepository.findByStatusOrderByIdAsc(DefenseStatus.SCHEDULED)).thenReturn(List.of(d1, d2));

        when(registrarSoapClient.registerOfficialDefense(eq("ETU-2026-001"), any(), any(), any(), any()))
                .thenReturn(new RegistrationResult("REG-2026-0001", "2026-11-26T21:00:00"));
        when(registrarSoapClient.registerOfficialDefense(eq("ETU-2026-002"), any(), any(), any(), any()))
                .thenThrow(new ExternalServiceUnavailableException("Service SOAP indisponible"));
        stubMarkPublishedAndReserveSlot();

        assertThatThrownBy(() -> workflowService.publishSchedule(5L))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageContaining("1 soutenance(s)");

        assertThat(d1.getStatus()).isEqualTo(DefenseStatus.PUBLISHED);
        assertThat(d2.getStatus()).isEqualTo(DefenseStatus.SCHEDULED);
        assertThat(draft.getStatus()).isEqualTo(ScheduleStatus.DRAFT);
        verify(persistenceService, times(1)).markDefensePublishedAndReserveSlot(d1, "REG-2026-0001");
        verify(persistenceService, never()).markDefensePublishedAndReserveSlot(eq(d2), any());
        verify(scheduleRepository, never()).save(any());
    }

    // ---------- Nouveaux tests O5 ----------

    @Test
    void runOptimization_whenIncompleteJuryAndNoTeachersRegistered_shouldThrowBusinessRuleException() {
        DefenseRequest incomplete = new DefenseRequest(
                "ETU-2026-001", "Étudiant Test", "Sujet PFE",
                "PROF-01", null, null, DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(incomplete, "id", 1L);
        DefenseSlot slot = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(incomplete));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of());

        assertThatThrownBy(() -> workflowService.runOptimization())
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("enseignant");

        verifyNoInteractions(optimizerGrpcClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void runOptimization_shouldSendComposedOrMissingRolesBlankAndMergePublishedSlotsIntoTeacherUnavailabilities() {
        DefenseRequest d1 = new DefenseRequest(
                "ETU-2026-001", "Étudiant 1", "Sujet 1",
                "PROF-01", "PROF-02", null, DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(d1, "id", 1L);

        DefenseRequest d2 = new DefenseRequest(
                "ETU-2026-002", "Étudiant 2", "Sujet 2",
                "PROF-03", "PROF-04", "PROF-05", DefenseStatus.SCHEDULED
        );
        d2.setPresidentComposed(true);
        d2.setRapporteurComposed(true);
        ReflectionTestUtils.setField(d2, "id", 2L);

        DefenseRequest published = new DefenseRequest(
                "ETU-2026-009", "Étudiant Publié", "Sujet Publié",
                "PROF-01", "PROF-06", "PROF-07", DefenseStatus.PUBLISHED
        );
        published.setAssignedSlotCode("2026-12-08_10:00");
        published.setAssignedRoomCode("SALLE-A1");

        DefenseSlot slot1 = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        DefenseSlot slot2 = new DefenseSlot("2026-12-08_10:00", "SALLE-A2", true);

        Teacher t1 = new Teacher("PROF-01", "Prof 1", null);
        Teacher t2 = new Teacher("PROF-02", "Prof 2", null);
        Teacher t6 = new Teacher("PROF-06", "Prof 6", null);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(d1, d2));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot1, slot2));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of(t1, t2, t6));
        when(teacherUnavailabilityRepository.findAll())
                .thenReturn(List.of(new TeacherUnavailability("PROF-01", "2026-12-08_09:00")));
        when(defenseRepository.findByStatusOrderByIdAsc(DefenseStatus.PUBLISHED)).thenReturn(List.of(published));

        OptimizationResult optResult = new OptimizationResult(
                false, 2, 0, 0.0, List.of(),
                List.of(
                        new ProposedAssignmentDto("1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-06"),
                        new ProposedAssignmentDto("2", "2026-12-08_10:00", "SALLE-A2", "PROF-03", "PROF-02", "PROF-06")
                )
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(optResult);
        when(persistenceService.saveOptimizationResult(any(), any(), eq(ScheduleStatus.DRAFT), anyInt(), anyInt(), anyDouble()))
                .thenReturn(buildSchedule(11L, ScheduleStatus.DRAFT, 2, 0));

        workflowService.runOptimization();

        ArgumentCaptor<List<DefenseInput>> defensesCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<TeacherInput>> teachersCaptor = ArgumentCaptor.forClass(List.class);
        verify(optimizerGrpcClient).optimizeSchedule(defensesCaptor.capture(), any(), teachersCaptor.capture());

        assertThat(defensesCaptor.getValue())
                .containsExactly(
                        new DefenseInput("1", "PROF-01", "PROF-02", ""),
                        new DefenseInput("2", "PROF-03", "", "")
                );

        List<TeacherInput> sentTeachers = teachersCaptor.getValue();
        assertThat(sentTeachers).hasSize(3);
        assertThat(sentTeachers.get(0).code()).isEqualTo("PROF-01");
        assertThat(sentTeachers.get(0).unavailableSlotCodes())
                .containsExactlyInAnyOrder("2026-12-08_09:00", "2026-12-08_10:00");
        assertThat(sentTeachers.get(1).code()).isEqualTo("PROF-02");
        assertThat(sentTeachers.get(1).unavailableSlotCodes()).isEmpty();
        assertThat(sentTeachers.get(2).code()).isEqualTo("PROF-06");
        assertThat(sentTeachers.get(2).unavailableSlotCodes())
                .containsExactly("2026-12-08_10:00");
    }

    @Test
    void publishSchedule_whenScheduledDefenseHasIncompleteJury_shouldThrowBusinessRuleException() {
        DefenseSchedule draft = buildSchedule(6L, ScheduleStatus.DRAFT, 1, 0);
        DefenseRequest incomplete = new DefenseRequest(
                "ETU-2026-001", "Étudiant Test", "Sujet PFE",
                "PROF-01", null, "PROF-03", DefenseStatus.SCHEDULED
        );
        incomplete.setClearanceToken("CLR-11111111");
        incomplete.setAssignedSlotCode("2026-12-08_09:00");
        incomplete.setAssignedRoomCode("SALLE-A1");
        ReflectionTestUtils.setField(incomplete, "id", 1L);

        when(scheduleRepository.findById(6L)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findTopByOrderByIdDesc()).thenReturn(Optional.of(draft));
        when(defenseRepository.findByStatusOrderByIdAsc(DefenseStatus.SCHEDULED)).thenReturn(List.of(incomplete));

        assertThatThrownBy(() -> workflowService.publishSchedule(6L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("jury est incomplet");

        verifyNoInteractions(registrarSoapClient);
    }

    // ---------- Nouveaux tests replanification stable & moves ----------

    @Test
    @SuppressWarnings("unchecked")
    void runOptimization_forScheduledDefense_shouldSendPreferredSlotRoomAndComposedRolesOnly() {
        DefenseRequest scheduled = new DefenseRequest(
                "ETU-2026-001", "Étudiant 1", "Sujet 1",
                "PROF-01", "PROF-02", "PROF-03", DefenseStatus.SCHEDULED
        );
        scheduled.setAssignedSlotCode("2026-12-08_09:00");
        scheduled.setAssignedRoomCode("SALLE-A1");
        scheduled.setPresidentComposed(false);
        scheduled.setRapporteurComposed(true);
        ReflectionTestUtils.setField(scheduled, "id", 1L);

        DefenseRequest eligible = new DefenseRequest(
                "ETU-2026-002", "Étudiant 2", "Sujet 2",
                "PROF-04", null, null, DefenseStatus.ELIGIBLE
        );
        ReflectionTestUtils.setField(eligible, "id", 2L);

        DefenseSlot slot1 = new DefenseSlot("2026-12-08_09:00", "SALLE-A1", true);
        DefenseSlot slot2 = new DefenseSlot("2026-12-08_10:00", "SALLE-A2", true);
        Teacher t1 = new Teacher("PROF-01", "Prof 1", null);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(scheduled, eligible));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot1, slot2));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of(t1));
        when(teacherUnavailabilityRepository.findAll()).thenReturn(List.of());
        when(defenseRepository.findByStatusOrderByIdAsc(DefenseStatus.PUBLISHED)).thenReturn(List.of());

        OptimizationResult optResult = new OptimizationResult(
                false, 2, 0, 0.0, List.of(),
                List.of(
                        new ProposedAssignmentDto("1", "2026-12-08_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"),
                        new ProposedAssignmentDto("2", "2026-12-08_10:00", "SALLE-A2", "PROF-04", "PROF-05", "PROF-06")
                )
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(optResult);
        when(persistenceService.saveOptimizationResult(any(), any(), eq(ScheduleStatus.DRAFT), anyInt(), anyInt(), anyDouble()))
                .thenReturn(buildSchedule(12L, ScheduleStatus.DRAFT, 2, 0));

        workflowService.runOptimization();

        ArgumentCaptor<List<DefenseInput>> defensesCaptor = ArgumentCaptor.forClass(List.class);
        verify(optimizerGrpcClient).optimizeSchedule(defensesCaptor.capture(), any(), any());

        assertThat(defensesCaptor.getValue())
                .containsExactly(
                        new DefenseInput("1", "PROF-01", "PROF-02", "",
                                "2026-12-08_09:00", "SALLE-A1", "", "PROF-03"),
                        new DefenseInput("2", "PROF-04", "", "",
                                "", "", "", "")
                );
    }

    @Test
    void runOptimization_whenScheduledDefenseChangesSlotOrJury_shouldReturnMoveDetailsBeforeSaving() {
        DefenseRequest scheduled = buildScheduledDefense(1L, "ETU-2026-001", "CLR-11111111");
        DefenseSlot slot = new DefenseSlot("2026-06-15_10:00", "SALLE-A2", true);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(scheduled));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of());

        OptimizationResult optResult = new OptimizationResult(
                false, 1, 0, 0.0, List.of(),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_10:00", "SALLE-A2", "PROF-01", "PROF-02", "PROF-09"))
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(optResult);

        // Simule la mutation en place effectuée par saveOptimizationResult
        when(persistenceService.saveOptimizationResult(any(), any(), eq(ScheduleStatus.DRAFT), anyInt(), anyInt(), anyDouble()))
                .thenAnswer(inv -> {
                    scheduled.setAssignedSlotCode("2026-06-15_10:00");
                    scheduled.setAssignedRoomCode("SALLE-A2");
                    scheduled.setRapporteurCode("PROF-09");
                    return buildSchedule(13L, ScheduleStatus.DRAFT, 1, 0);
                });

        OptimizationRunResponseDto response = workflowService.runOptimization();

        assertThat(response.movedCount()).isEqualTo(1);
        assertThat(response.moves())
                .containsExactly(new MoveDto(
                        1L, "ETU-2026-001",
                        "2026-06-15_09:00", "SALLE-A1",
                        "2026-06-15_10:00", "SALLE-A2",
                        "PROF-02", "PROF-02",
                        "PROF-03", "PROF-09"
                ));
    }

    @Test
    void runOptimization_whenScheduledDefenseUnchanged_shouldReturnZeroMoves() {
        DefenseRequest scheduled = buildScheduledDefense(1L, "ETU-2026-001", "CLR-11111111");
        DefenseSlot slot = new DefenseSlot("2026-06-15_09:00", "SALLE-A1", true);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(scheduled));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of());

        OptimizationResult optResult = new OptimizationResult(
                false, 1, 0, 0.0, List.of(),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(optResult);
        when(persistenceService.saveOptimizationResult(any(), any(), eq(ScheduleStatus.DRAFT), anyInt(), anyInt(), anyDouble()))
                .thenReturn(buildSchedule(14L, ScheduleStatus.DRAFT, 1, 0));

        OptimizationRunResponseDto response = workflowService.runOptimization();

        assertThat(response.movedCount()).isZero();
        assertThat(response.moves()).isEmpty();
    }

    @Test
    void runOptimization_forEligibleDefense_shouldNotCountAsMove() {
        DefenseRequest eligible = buildDefense(1L, "ETU-2026-001", DefenseStatus.ELIGIBLE, "CLR-11111111");
        DefenseSlot slot = new DefenseSlot("2026-06-15_09:00", "SALLE-A1", true);

        when(defenseRepository.findByStatusInOrderByIdAsc(List.of(DefenseStatus.ELIGIBLE, DefenseStatus.SCHEDULED)))
                .thenReturn(List.of(eligible));
        when(slotRepository.findByAvailableTrueOrderByIdAsc()).thenReturn(List.of(slot));
        when(teacherRepository.findAllByOrderByCodeAsc()).thenReturn(List.of());

        OptimizationResult optResult = new OptimizationResult(
                false, 1, 0, 0.0, List.of(),
                List.of(new ProposedAssignmentDto("1", "2026-06-15_09:00", "SALLE-A1", "PROF-01", "PROF-02", "PROF-03"))
        );
        when(optimizerGrpcClient.optimizeSchedule(any(), any(), any())).thenReturn(optResult);
        when(persistenceService.saveOptimizationResult(any(), any(), eq(ScheduleStatus.DRAFT), anyInt(), anyInt(), anyDouble()))
                .thenReturn(buildSchedule(15L, ScheduleStatus.DRAFT, 1, 0));

        OptimizationRunResponseDto response = workflowService.runOptimization();

        assertThat(response.movedCount()).isZero();
        assertThat(response.moves()).isEmpty();
    }

    private void stubMarkPublishedAndReserveSlot() {
        when(persistenceService.markDefensePublishedAndReserveSlot(any(DefenseRequest.class), any()))
                .thenAnswer(inv -> {
                    DefenseRequest req = inv.getArgument(0);
                    String code = inv.getArgument(1);
                    req.setRegistryCode(code);
                    req.setStatus(DefenseStatus.PUBLISHED);
                    return req;
                });
    }

    private DefenseRequest buildDefense(Long id, String matricule, DefenseStatus status, String token) {
        DefenseRequest d = new DefenseRequest(
                matricule, "Étudiant Test", "Sujet PFE",
                "PROF-01", "PROF-02", "PROF-03", status
        );
        d.setClearanceToken(token);
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }

    private DefenseRequest buildScheduledDefense(Long id, String matricule, String token) {
        DefenseRequest d = buildDefense(id, matricule, DefenseStatus.SCHEDULED, token);
        d.setAssignedSlotCode("2026-06-15_09:00");
        d.setAssignedRoomCode("SALLE-A1");
        return d;
    }

    private DefenseSchedule buildSchedule(Long id, ScheduleStatus status, int assigned, int conflicts) {
        DefenseSchedule schedule = new DefenseSchedule(LocalDateTime.now(), status, assigned, conflicts, 0.0);
        ReflectionTestUtils.setField(schedule, "id", id);
        return schedule;
    }
}