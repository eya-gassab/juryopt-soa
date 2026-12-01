export type DefenseStatus =
  | 'ELIGIBLE'
  | 'PROVISIONAL_PENDING_CLEARANCE'
  | 'SCHEDULED'
  | 'PUBLISHED';

export interface Defense {
  id: number;
  studentMatricule: string;
  studentName?: string | null;
  projectTitle: string;
  supervisorCode: string;
  presidentCode?: string | null;
  rapporteurCode?: string | null;
  status: DefenseStatus;
  clearanceToken?: string | null;
  registryCode?: string | null;
  assignedSlotCode?: string | null;
  assignedRoomCode?: string | null;
}

export interface Teacher {
  id: number;
  code: string;
  fullName: string;
  email?: string | null;
}

export interface Unavailability {
  id: number;
  teacherCode?: string;
  slotCode: string;
}

export interface Slot {
  id: number;
  slotCode: string;
  roomCode: string;
  available: boolean;
}

export type ScheduleStatus = 'DRAFT' | 'UNOPTIMIZED_FALLBACK' | 'PUBLISHED';

export interface ScheduleSummary {
  id: number;
  createdAt: string;
  status: ScheduleStatus;
  totalAssigned: number;
  conflictCount: number;
  balanceScore: number;
}

export interface OptimizationStep {
  stage: string;
  passNumber: number;
  assignedCount: number;
  conflictCount: number;
  balanceScore: number;
}

export interface OptimizationAssignment {
  requestId: string;
  slotCode: string;
  roomCode: string;
  supervisorCode: string;
  presidentCode: string;
  rapporteurCode: string;
}

export interface OptimizationMove {
  requestId: number;
  studentMatricule: string;
  oldSlotCode: string;
  oldRoomCode: string;
  newSlotCode: string;
  newRoomCode: string;
  oldPresidentCode?: string | null;
  newPresidentCode?: string | null;
  oldRapporteurCode?: string | null;
  newRapporteurCode?: string | null;
}

export interface OptimizationRun {
  scheduleId: number;
  createdAt: string;
  status: ScheduleStatus;
  fallbackUsed: boolean;
  totalAssigned: number;
  conflictCount: number;
  balanceScore: number;
  steps: OptimizationStep[];
  assignments: OptimizationAssignment[];
  movedCount: number;
  moves: OptimizationMove[];
}

export type ConflictType = 'ROOM_DOUBLE_BOOKING' | 'TEACHER_DOUBLE_BOOKING';

export interface Conflict {
  type: ConflictType;
  slotCode: string;
  resourceCode: string;
  requestIds: string[];
}

export interface PublishedDefense {
  defenseId: number;
  studentMatricule: string;
  registryCode: string;
  status: DefenseStatus;
  alreadyRegistered: boolean;
}

export interface PublicationResult {
  scheduleId: number;
  scheduleStatus: ScheduleStatus;
  publishedCount: number;
  defenses: PublishedDefense[];
}

export interface ProblemDetail {
  title?: string;
  detail?: string;
  status: number;
  reason?: string;
  studentMatricule?: string;
  creditsEarned?: number;
  requiredCredits?: number;
  conflicts?: Conflict[];
  errors?: Record<string, string>;
}
