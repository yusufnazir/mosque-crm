import { ApiClient } from './api';

export type ChangeRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED';
export type FamilyMatchType = 'NO_MATCH' | 'EXISTING_MEMBER' | 'POSSIBLE_MATCH';

/** A member's proposed profile edit, awaiting admin approval. */
export interface PersonChangeRequestDTO {
  id: number;
  personId: number;
  memberName?: string | null;
  memberEmail?: string | null;
  status: ChangeRequestStatus;

  firstName?: string | null;
  lastName?: string | null;
  gender?: string | null;
  dateOfBirth?: string | null;
  email?: string | null;
  phone?: string | null;
  phoneSecondary?: string | null;
  address?: string | null;
  city?: string | null;
  country?: string | null;
  postalCode?: string | null;
  idNumber?: string | null;

  currentFirstName?: string | null;
  currentLastName?: string | null;
  currentGender?: string | null;
  currentDateOfBirth?: string | null;
  currentEmail?: string | null;
  currentPhone?: string | null;
  currentPhoneSecondary?: string | null;
  currentAddress?: string | null;
  currentCity?: string | null;
  currentCountry?: string | null;
  currentPostalCode?: string | null;
  currentIdNumber?: string | null;

  changedFields: string[];

  memberNote?: string | null;
  reviewedAt?: string | null;
  reviewedBy?: string | null;
  rejectionReason?: string | null;
  submittedAt: string;
}

export interface PersonChangeRequestCreateDTO {
  firstName: string;
  lastName?: string;
  gender?: string;
  dateOfBirth?: string;
  email?: string;
  phone?: string;
  phoneSecondary?: string;
  address?: string;
  city?: string;
  country?: string;
  postalCode?: string;
  idNumber?: string;
  memberNote?: string;
}

/** A member's request to add a person to their family. */
export interface FamilyLinkRequestDTO {
  id: number;
  requesterPersonId: number;
  requesterName?: string | null;
  requesterEmail?: string | null;
  status: ChangeRequestStatus;

  firstName: string;
  lastName: string;
  dateOfBirth?: string | null;
  idNumber?: string | null;
  gender?: string | null;
  email?: string | null;
  phone?: string | null;
  phoneSecondary?: string | null;
  relationshipType: 'CHILD' | 'SPOUSE';

  matchedPersonId?: number | null;
  matchedPersonName?: string | null;
  matchType: FamilyMatchType;
  matchedOn?: string | null;

  memberNote?: string | null;
  reviewedAt?: string | null;
  reviewedBy?: string | null;
  rejectionReason?: string | null;
  submittedAt: string;
}

export interface FamilyLinkRequestCreateDTO {
  firstName: string;
  lastName: string;
  dateOfBirth: string;
  idNumber?: string;
  gender: string;
  email?: string;
  phone?: string;
  phoneSecondary?: string;
  relationshipType?: 'CHILD' | 'SPOUSE';
  memberNote?: string;
}

export interface PendingChangeCountDTO {
  profilePending: number;
  familyPending: number;
  total: number;
}

function withStatus(base: string, status?: string) {
  return status ? `${base}?status=${encodeURIComponent(status)}` : base;
}

export const memberChangeApi = {
  // ── Member self-service ──────────────────────────────────────────
  getMyProfileChanges: () =>
    ApiClient.get<PersonChangeRequestDTO[]>('/member/change-requests/profile'),

  submitProfileChange: (data: PersonChangeRequestCreateDTO) =>
    ApiClient.post<PersonChangeRequestDTO>('/member/change-requests/profile', data),

  getMyFamilyRequests: () =>
    ApiClient.get<FamilyLinkRequestDTO[]>('/member/change-requests/family'),

  submitFamilyRequest: (data: FamilyLinkRequestCreateDTO) =>
    ApiClient.post<FamilyLinkRequestDTO>('/member/change-requests/family', data),

  /** Update a pending family request (the backend creates a new one if it was already reviewed). */
  updateFamilyRequest: (id: number, data: FamilyLinkRequestCreateDTO) =>
    ApiClient.put<FamilyLinkRequestDTO>(`/member/change-requests/family/${id}`, data),

  // ── Admin ───────────────────────────────────────────────────────
  listProfileChanges: (status?: string) =>
    ApiClient.get<PersonChangeRequestDTO[]>(withStatus('/admin/member-change-requests/profile', status)),

  getProfileChange: (id: number) =>
    ApiClient.get<PersonChangeRequestDTO>(`/admin/member-change-requests/profile/${id}`),

  reviewProfileChange: (id: number, action: 'approve' | 'reject', rejectionReason?: string) =>
    ApiClient.put<PersonChangeRequestDTO>(`/admin/member-change-requests/profile/${id}/review`, {
      action,
      rejectionReason,
    }),

  listFamilyRequests: (status?: string) =>
    ApiClient.get<FamilyLinkRequestDTO[]>(withStatus('/admin/member-change-requests/family', status)),

  getFamilyRequest: (id: number) =>
    ApiClient.get<FamilyLinkRequestDTO>(`/admin/member-change-requests/family/${id}`),

  reviewFamilyRequest: (id: number, action: 'approve' | 'reject', rejectionReason?: string) =>
    ApiClient.put<FamilyLinkRequestDTO>(`/admin/member-change-requests/family/${id}/review`, {
      action,
      rejectionReason,
    }),

  getPendingCount: () =>
    ApiClient.get<PendingChangeCountDTO>('/admin/member-change-requests/pending-count'),
};

/**
 * The ApiClient throws an Error whose message is the raw JSON body of a failed request, e.g.
 * `{"error":"..."}`. Pull the human-readable message out of it.
 */
export function extractChangeApiError(error: unknown, fallback: string): string {
  if (!(error instanceof Error) || !error.message) {
    return fallback;
  }
  try {
    const parsed = JSON.parse(error.message) as { error?: string; message?: string };
    return parsed.error || parsed.message || fallback;
  } catch {
    return error.message || fallback;
  }
}
