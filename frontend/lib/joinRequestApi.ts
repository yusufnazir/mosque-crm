import { ApiClient } from './api';

export interface JoinRequestDTO {
  id: number;
  organizationId: number;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  firstName: string;
  lastName: string;
  email?: string | null;
  phone?: string;
  gender?: string;
  dateOfBirth?: string;
  address?: string;
  city?: string;
  country?: string;
  postalCode?: string;
  idNumber?: string;
  reviewedAt?: string;
  reviewedBy?: string;
  rejectionReason?: string;
  personId?: number;
  submittedAt: string;
  termsVersionId?: number;
  termsVersionNumber?: number;
  termsTitle?: string;
  termsAcceptedAt?: string;
  /** Only present right after approving a request that has no email address. */
  activationUrl?: string | null;
  /** EMAIL or WHATSAPP — the channel that carried the message announcing the decision. */
  messageChannel?: 'EMAIL' | 'WHATSAPP' | null;
  /** QUEUED (waiting in the WhatsApp outbox), SENT (accepted), NOT_SENT (nothing left the app). */
  messageStatus?: 'QUEUED' | 'SENT' | 'NOT_SENT' | null;
  /** The WhatsApp outbox row behind the message, when it went out over WhatsApp. */
  messageOutboundId?: number | null;
  /** Why nothing was sent, or the last delivery error. */
  messageError?: string | null;
  messageAt?: string | null;
  /** Live WhatsApp receipt of the outbox row (0 pending, 1 server, 2 device, 3 read, -1 error). */
  messageAck?: number | null;
  messageAckName?: string | null;
}

export interface JoinRequestCreateDTO {
  orgHandle: string;
  firstName: string;
  lastName: string;
  email?: string;
  phone?: string;
  gender?: string;
  dateOfBirth?: string;
  address?: string;
  city?: string;
  country?: string;
  postalCode?: string;
  idNumber?: string;
  acceptedTermsVersionId?: number;
}

export interface ValidateTokenResponse {
  firstName: string;
  lastName: string;
  email?: string | null;
  phone?: string | null;
  /** Email address, or the phone number when the applicant has no email. */
  username?: string | null;
}

export interface CompleteRegistrationRequest {
  token: string;
  password: string;
}

export interface CompleteRegistrationResponse {
  orgHandle: string;
}

export const joinRequestApi = {
  /** Public — submit a membership application. No auth required. */
  apply: (data: JoinRequestCreateDTO) =>
    ApiClient.post<JoinRequestDTO>('/join-requests/apply', data),

  /** Public — validate an approval token. No auth required. */
  validateToken: (token: string) =>
    ApiClient.get<ValidateTokenResponse>(`/join-requests/validate-token?token=${encodeURIComponent(token)}`),

  /** Public — complete registration (set password). No auth required. */
  completeRegistration: (data: CompleteRegistrationRequest) =>
    ApiClient.post<CompleteRegistrationResponse>('/join-requests/complete-registration', data),

  /** Admin — list all join requests, optionally filtered by status. */
  getAll: (status?: string) =>
    ApiClient.get<JoinRequestDTO[]>(`/join-requests${status ? `?status=${status}` : ''}`),

  /** Admin — get a join request by ID. */
  getById: (id: number) => ApiClient.get<JoinRequestDTO>(`/join-requests/${id}`),

  /** Admin — approve or reject a join request. */
  review: (id: number, action: 'approve' | 'reject', rejectionReason?: string) =>
    ApiClient.put<JoinRequestDTO>(`/join-requests/${id}/review`, { action, rejectionReason }),

  /** Admin — re-send the message that announced the decision (approval or rejection). */
  resendMessage: (id: number) =>
    ApiClient.post<JoinRequestDTO>(`/join-requests/${id}/resend-message`, {}),

  /**
   * Admin — correct the applicant's email and/or phone. The approval message is sent to the
   * phone stored on the request, so this is where a wrong country code gets fixed.
   */
  updateContact: (id: number, data: { email?: string; phone?: string }) =>
    ApiClient.put<JoinRequestDTO>(`/join-requests/${id}/contact`, data),

  /** Admin — delete a join request. */
  remove: (id: number) =>
    ApiClient.delete(`/join-requests/${id}`),

  /** Admin — send a membership invitation email to a prospective member. */
  invite: (email: string) =>
    ApiClient.post<{ message: string }>('/join-requests/invite', { email }),

  /** Admin — get the count of pending join requests. */
  getPendingCount: () =>
    ApiClient.get<{ count: number }>('/join-requests/pending-count'),
};
