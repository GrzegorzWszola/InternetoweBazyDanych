export type Role = 'USER' | 'ADMIN';
export type ClearanceLevel = 'BASIC' | 'ADVANCED' | 'SPECIALIST';
export type EquipmentStatus = 'AVAILABLE' | 'IN_SERVICE' | 'RETIRED';
export type ItemCondition = 'NEW' | 'GOOD' | 'WORN' | 'DAMAGED';
export type ReservationStatus = 'PENDING' | 'APPROVED' | 'ISSUED' | 'RETURNED';

export interface User {
  id: number;
  firstName: string;
  lastName: string;
  email: string;
  role: Role;
  clearanceLevel: ClearanceLevel;
}

export interface AuthResponse {
  token: string;
  expiresAt: string;
  user: User;
}

export interface Equipment {
  id: number;
  categoryId?: number;
  categoryName?: string;
  departmentId?: number;
  departmentName?: string;
  hazardClassId?: number;
  hazardClassName?: string;
  /** Clearance level required to borrow this unit (F9) */
  hazardRequiredLevel?: ClearanceLevel | null;
  modelId?: number;
  name: string;
  inventoryNumber: string;
  serialNumber?: string;
  description?: string;
  status: EquipmentStatus;
  /** Current physical condition of this unit */
  condition?: ItemCondition;
  /** Wear details of this unit, e.g. scratches, battery health */
  conditionDetails?: Record<string, any> | null;
  /** Technical specification of the model */
  specs?: Record<string, any>;
}

export interface Reservation {
  id: number;
  userId: number;
  userName?: string;
  itemId: number;
  modelName?: string;
  inventoryNumber?: string;
  serialNumber?: string;
  startDate: string;
  endDate: string;
  status: ReservationStatus;
  createdAt: string;
  issuedAt?: string;
  returnedAt?: string;
  issueNote?: string;
  returnNote?: string;
  /** F10 long-term (semester / grant) reservation */
  longTerm?: boolean;
  purpose?: string | null;
}

export type HistoryStatus = ReservationStatus | ArchiveReason;

/**
 * One request in a unit's or user's history.
 * archived = false: row of reservation (in progress or returned),
 * archived = true: row of reservation_archive (rejected or cancelled).
 */
export interface HistoryEntry {
  requestId: number;
  archived: boolean;
  status: HistoryStatus;
  userId: number;
  userName?: string;
  itemId: number;
  modelName?: string;
  inventoryNumber?: string;
  startDate: string;
  endDate: string;
  createdAt: string;
  issuedAt?: string | null;
  returnedAt?: string | null;
  archivedAt?: string | null;
  issueNote?: string | null;
  returnNote?: string | null;
  reason?: string | null;
  longTerm?: boolean;
  purpose?: string | null;
}

/** Row of the overdue returns report (F11) */
export interface OverdueEntry {
  reservationId: number;
  userId: number;
  userName: string;
  userEmail: string;
  itemId: number;
  equipmentName: string;
  inventoryNumber: string;
  startDate: string;
  endDate: string;
  issuedAt?: string | null;
  daysOverdue: number;
  longTerm?: boolean;
}

export interface Category {
  id: number;
  name: string;
}

export interface Department {
  id: number;
  name: string;
  location?: string;
}

export interface HazardClass {
  id: number;
  name: string;
  requiredLevel: ClearanceLevel;
  safetyInstructions?: string;
}

/** Body of POST /equipment (new model + first unit) and PUT /equipment/{id} */
export interface EquipmentPayload {
  categoryId: number;
  departmentId: number;
  hazardClassId?: number;
  name: string;
  description?: string;
  specs?: Record<string, any>;
  inventoryNumber: string;
  serialNumber?: string;
  status?: EquipmentStatus;
  condition?: ItemCondition;
  conditionDetails?: Record<string, any>;
}

/** Body of POST /equipment-items (another unit of an existing model) */
export interface EquipmentItemPayload {
  modelId: number;
  serialNumber: string;
  inventoryNumber: string;
  status?: EquipmentStatus;
  condition?: ItemCondition;
  conditionDetails?: Record<string, any>;
}

/** Active reservation period of a unit (no user data), for the availability calendar */
export interface BookedPeriod {
  startDate: string;
  endDate: string;
  status: ReservationStatus;
}

export interface AvailabilityResponse {
  itemId: number;
  from: string;
  to: string;
  available: boolean;
  reason?: string;
}

export type ArchiveReason = 'CANCELLED' | 'REJECTED';

/** Rejected or cancelled request (moved from reservation to reservation_archive) */
export interface ReservationArchive {
  id: number;
  originalId: number;
  userId: number;
  userName?: string;
  itemId: number;
  modelName?: string;
  inventoryNumber?: string;
  startDate: string;
  endDate: string;
  finalStatus: ArchiveReason;
  createdAt: string;
  archivedAt: string;
  reason?: string | null;
  longTerm?: boolean;
  purpose?: string | null;
}
