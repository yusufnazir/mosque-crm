import { RelationshipResponse, PersonSearchResult } from '../types';

/**
 * Returned instead of throwing when the backend rejects a request due to
 * plan entitlement / limit restrictions.  Callers can check with
 * `isPlanRestriction(result)` before using the data.
 */
export interface PlanRestriction {
  __planRestriction: true;
  code: 'PLAN_ENTITLEMENT_REQUIRED' | 'PLAN_LIMIT_EXCEEDED';
  featureKey?: string;
  message: string;
  limit?: number;
  current?: number;
}

export function isPlanRestriction(value: unknown): value is PlanRestriction {
  return typeof value === 'object' && value !== null && (value as any).__planRestriction === true;
}

/**
 * Extracts a PlanRestriction from a thrown Error whose message may be a raw
 * JSON string returned by the backend when the GlobalExceptionHandler fires
 * before the structured format is recognised (e.g. `{"error":"Plan limit…"}`
 * or the fully structured `{"code":"PLAN_LIMIT_EXCEEDED",…}`).
 *
 * Returns a PlanRestriction if detected, otherwise null.
 */
export function parsePlanRestrictionFromError(err: unknown): PlanRestriction | null {
  if (!err || !(err instanceof Error)) return null;
  try {
    const body = JSON.parse(err.message);
    // Structured format from GlobalExceptionHandler
    if (body.code === 'PLAN_LIMIT_EXCEEDED' || body.code === 'PLAN_ENTITLEMENT_REQUIRED') {
      return {
        __planRestriction: true,
        code: body.code,
        featureKey: body.featureKey,
        message: body.message || err.message,
        ...(body.limit !== undefined ? { limit: Number(body.limit) } : {}),
        ...(body.current !== undefined ? { current: Number(body.current) } : {}),
      };
    }
    // Fallback: {"error":"Plan limit exceeded for 'key': limit=N, current=M"}
    const raw: string = body.error || body.message || '';
    if (raw.toLowerCase().includes('plan limit exceeded') || raw.toLowerCase().includes('plan_limit_exceeded')) {
      return {
        __planRestriction: true,
        code: 'PLAN_LIMIT_EXCEEDED',
        message: raw,
      };
    }
  } catch { /* not JSON */ }
  // Plain text fallback
  if (
    err.message.toLowerCase().includes('plan limit exceeded') ||
    err.message.toLowerCase().includes('plan_limit_exceeded')
  ) {
    return {
      __planRestriction: true,
      code: 'PLAN_LIMIT_EXCEEDED',
      message: err.message,
    };
  }
  return null;
}

/** Parsed JSON error body from ApiClient (`Error.message` holds response text). */
export function parseApiErrorBody(err: unknown): Record<string, string> | null {
  if (!err || !(err instanceof Error)) return null;
  try {
    const body = JSON.parse(err.message);
    if (body && typeof body === 'object') {
      const out: Record<string, string> = {};
      for (const [k, v] of Object.entries(body)) {
        if (v != null) out[k] = String(v);
      }
      return out;
    }
  } catch { /* not JSON */ }
  return null;
}

export type EventStatusUpdateErrorResult = {
  message: string;
  /** Switch to Resources tab when close blocked by active assignments */
  goToResourcesTab?: boolean;
};

/**
 * Resolves a user-visible message when changing event status fails.
 */
export function resolveEventStatusUpdateError(
  err: unknown,
  options: {
    fallback: string;
    closeBlockedMessage: (count: string | number) => string;
  }
): EventStatusUpdateErrorResult {
  const body = parseApiErrorBody(err);
  if (body?.code === 'ACTIVE_RESOURCE_ASSIGNMENTS') {
    return {
      message: options.closeBlockedMessage(body.activeCount ?? '?'),
      goToResourcesTab: true,
    };
  }

  const detail = body?.error || body?.message;
  if (detail) {
    const lower = detail.toLowerCase();
    if (lower.includes('resource assignment') && lower.includes('active')) {
      const count = detail.match(/(\d+)/)?.[1] ?? '?';
      return {
        message: options.closeBlockedMessage(count),
        goToResourcesTab: true,
      };
    }
    return { message: detail };
  }

  if (err instanceof Error && err.message && !err.message.startsWith('{')) {
    return { message: err.message };
  }

  return { message: options.fallback };
}

/**
 * Returned when the backend responds with 402 because the tenant's
 * subscription is inactive (canceled, expired, or missing).
 * The SubscriptionContext listens for this via a custom event.
 */
export interface SubscriptionInactive {
  __subscriptionInactive: true;
  code: string;
  message: string;
}

export function isSubscriptionInactive(value: unknown): value is SubscriptionInactive {
  return typeof value === 'object' && value !== null && (value as any).__subscriptionInactive === true;
}

/** Custom event fired when a 402 is received so the layout can show the overlay */
export const SUBSCRIPTION_INACTIVE_EVENT = 'subscription:inactive';

/**
 * BFF API Client.
 *
 * All requests go to /api/* on the SAME ORIGIN (Next.js server).
 * The Next.js API proxy handles:
 *  - Forwarding to Spring Boot on localhost:8080
 *  - Attaching the JWT from the httpOnly session cookie
 *
 * The browser never sees or stores the JWT — it's all in httpOnly cookies.
 * No CORS issues — everything is same-origin.
 */

const API_BASE_URL = '/api';

export class ApiClient {
  private static getHeaders(): HeadersInit {
    const organizationId = typeof window !== 'undefined' ? localStorage.getItem('selectedOrganizationId') : null;
    return {
      'Content-Type': 'application/json',
      ...(organizationId ? { 'X-Organization-Id': organizationId } : {}),
    };
  }

  private static async handleResponse<T>(response: Response): Promise<T> {
    if (!response.ok) {
      // 401 = session expired or not authenticated
      if (response.status === 401) {
        if (typeof window !== 'undefined') {
          // Don't redirect to login if already on an auth page — prevents overriding
          // router.push('/dashboard') that fires right after login form submission.
          const onAuthPage = window.location.pathname.includes('/login') ||
                             window.location.pathname.includes('/set-password') ||
                             window.location.pathname.includes('/reset-password');
          if (!onAuthPage) {
            // Redirect to login — the httpOnly cookie has already been cleared by the proxy
            setTimeout(() => {
              window.location.href = '/login';
            }, 100);
          }
        }
        throw new Error('Authentication required. Please login again.');
      }

      // 402 = subscription inactive (canceled, expired, or missing)
      if (response.status === 402) {
        const errorText = await response.text();
        let code = 'SUBSCRIPTION_INACTIVE';
        let message = 'Your subscription is inactive.';
        try {
          const body = JSON.parse(errorText);
          code = body.code || code;
          message = body.message || message;
        } catch { /* not JSON */ }
        // READ_ONLY mutations return 402 but the subscription is still valid — refresh status instead
        if (typeof window !== 'undefined' && code !== 'SUBSCRIPTION_READ_ONLY') {
          window.dispatchEvent(new CustomEvent(SUBSCRIPTION_INACTIVE_EVENT, { detail: { code, message } }));
        }
        return {
          __subscriptionInactive: true,
          code,
          message,
        } as unknown as T;
      }

      if (response.status === 403) {
        const errorText = await response.text();
        try {
          const body = JSON.parse(errorText);
          if (body.code === 'PLAN_ENTITLEMENT_REQUIRED' || body.code === 'PLAN_LIMIT_EXCEEDED') {
            return {
              __planRestriction: true,
              code: body.code,
              featureKey: body.featureKey,
              message: body.message || 'Feature not available on your plan',
              ...(body.limit !== undefined ? { limit: body.limit } : {}),
              ...(body.current !== undefined ? { current: body.current } : {}),
            } as unknown as T;
          }
        } catch {
          // not JSON, fall through
        }
        throw new Error(errorText || 'Access denied');
      }

      if (response.status === 404) {
        const errorText = await response.text();
        throw new Error(errorText || 'Resource not found');
      }

      const errorText = await response.text();
      throw new Error(errorText || `HTTP ${response.status}: ${response.statusText}`);
    }

    const text = await response.text();
    if (!text) return undefined as unknown as T;
    try {
      return JSON.parse(text) as T;
    } catch {
      return text as unknown as T;
    }
  }

  static async get<T>(endpoint: string): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'GET',
      headers: this.getHeaders(),
    });
    return this.handleResponse<T>(response);
  }

  static async post<T>(endpoint: string, data?: any): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'POST',
      headers: this.getHeaders(),
      body: JSON.stringify(data),
    });
    return this.handleResponse<T>(response);
  }

  static async put<T>(endpoint: string, data: any): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'PUT',
      headers: this.getHeaders(),
      body: JSON.stringify(data),
    });
    return this.handleResponse<T>(response);
  }

  static async delete(endpoint: string): Promise<void> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'DELETE',
      headers: this.getHeaders(),
    });
    await this.handleResponse<void>(response);
  }

  /** DELETE that returns the parsed response body (e.g. the updated collection). */
  static async deleteWithResponse<T>(endpoint: string): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'DELETE',
      headers: this.getHeaders(),
    });
    return this.handleResponse<T>(response);
  }

  static async patch<T>(endpoint: string, data?: any): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'PATCH',
      headers: this.getHeaders(),
      body: data != null ? JSON.stringify(data) : undefined,
    });
    return this.handleResponse<T>(response);
  }

  /**
   * POST arbitrary FormData (multipart/form-data).
   * Do NOT set Content-Type — the browser will generate the boundary automatically.
   */
  static async postMultipart<T>(endpoint: string, formData: FormData): Promise<T> {
    const organizationId = typeof window !== 'undefined' ? localStorage.getItem('selectedOrganizationId') : null;
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'POST',
      headers: {
        ...(organizationId ? { 'X-Organization-Id': organizationId } : {}),
      },
      body: formData,
    });
    return this.handleResponse<T>(response);
  }

  /**
   * Upload a file via multipart/form-data.
   * Do NOT set Content-Type — the browser will generate the boundary automatically.
   */
  static async uploadFile<T>(endpoint: string, file: File, fieldName = 'file'): Promise<T> {
    const organizationId = typeof window !== 'undefined' ? localStorage.getItem('selectedOrganizationId') : null;
    const formData = new FormData();
    formData.append(fieldName, file);

    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'POST',
      headers: {
        ...(organizationId ? { 'X-Organization-Id': organizationId } : {}),
      },
      body: formData,
    });
    return this.handleResponse<T>(response);
  }

  /**
   * Upload a file like {@link uploadFile}, but report upload progress (0–100).
   *
   * `fetch` exposes no upload progress, so this uses XMLHttpRequest and feeds the
   * browser's `upload.progress` events to the caller — the UI can then show a real
   * progress bar instead of an opaque spinner.
   */
  static uploadFileWithProgress<T>(
    endpoint: string,
    file: File,
    onProgress?: (percent: number) => void,
    fieldName = 'file',
  ): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      const organizationId = typeof window !== 'undefined' ? localStorage.getItem('selectedOrganizationId') : null;
      const formData = new FormData();
      formData.append(fieldName, file);

      const xhr = new XMLHttpRequest();
      xhr.open('POST', `${API_BASE_URL}${endpoint}`);
      if (organizationId) xhr.setRequestHeader('X-Organization-Id', organizationId);

      if (onProgress) {
        xhr.upload.onprogress = (event) => {
          if (event.lengthComputable && event.total > 0) {
            onProgress(Math.min(100, Math.round((event.loaded / event.total) * 100)));
          }
        };
      }

      xhr.onload = async () => {
        const response = new Response(xhr.responseText, {
          status: xhr.status,
          statusText: xhr.statusText,
        });
        try {
          resolve(await ApiClient.handleResponse<T>(response));
        } catch (err) {
          reject(err);
        }
      };
      xhr.onerror = () => reject(new Error('Network error during upload'));
      xhr.onabort = () => reject(new Error('Upload cancelled'));
      xhr.send(formData);
    });
  }

  /**
   * Fetch a binary resource (e.g. PDF) and return it as a Blob.
   */
  static async getBlob(endpoint: string): Promise<Blob> {
    const organizationId = typeof window !== 'undefined' ? localStorage.getItem('selectedOrganizationId') : null;
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method: 'GET',
      headers: {
        ...(organizationId ? { 'X-Organization-Id': organizationId } : {}),
      },
    });
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}: failed to download file`);
    }
    return response.blob();
  }
}

// Auth API
export const authApi = {
  login: async (credentials: { username: string; password: string }) => {
    const response = await fetch(`${API_BASE_URL}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(credentials),
    });
    if (!response.ok) {
      // Parse structured JSON error from backend
      try {
        const error = await response.json();
        throw { code: error.code || 'login_failed', message: error.message || 'Login failed' };
      } catch (e: any) {
        if (e.code) throw e; // Already parsed
        throw { code: 'login_failed', message: 'Login failed. Please try again.' };
      }
    }
    return response.json();
  },
  changePassword: (data: { oldPassword: string; newPassword: string }) =>
    ApiClient.post('/auth/change-password', data),
};

// User Preferences API
export const preferencesApi = {
  get: () => ApiClient.get<{ language: 'en' | 'nl'; preferredLanguage: 'en' | 'nl' | null }>('/me/preferences'),
  updateLanguage: (language: 'en' | 'nl' | null) =>
    ApiClient.put('/me/preferences/language', { language }),
};

// Member API (backed by person+membership domain)

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface AgeGenderBucket {
  bucket: string;
  gender: string;
  count: number;
}

export interface MemberFilterCriteria {
  firstName?: string;
  lastName?: string;
  email?: string;
  phone?: string;
  statuses?: string[];
  gender?: string;
  minAge?: number;
  maxAge?: number;
  hasEmail?: boolean;
  hasPhone?: boolean;
  groupIds?: number[];
  joinedFrom?: string; // ISO date YYYY-MM-DD
  joinedTo?: string;   // ISO date YYYY-MM-DD
}

export type MemberAccountStatus =
  | 'ELIGIBLE_EMAIL' | 'ELIGIBLE_WHATSAPP' | 'ALREADY_HAS_ACCOUNT' | 'INACTIVE'
  | 'NO_VALID_CONTACT' | 'CONTACT_IN_USE' | 'NOT_FOUND'
  | 'CREATED_EMAIL' | 'CREATED_WHATSAPP' | 'CREATED_NO_NOTIFICATION'
  | 'RESENT_EMAIL' | 'RESENT_WHATSAPP' | 'RESENT_NO_NOTIFICATION' | 'NOT_RESENDABLE'
  | 'PLAN_LIMIT_REACHED' | 'FAILED';

/** Channel the activation link is tried on first; the other one is the fallback. */
export type MemberAccountChannel = 'EMAIL' | 'WHATSAPP';

export interface MemberAccountCreateOptions {
  /** Channel tried first; the other one is used as the fallback. */
  preferredChannel?: MemberAccountChannel;
  /** Attach the member guide PDF when it can be rendered. */
  attachGuide?: boolean;
  /** Attach the active membership terms / user policy PDF when one exists. */
  attachTerms?: boolean;
}

export interface MemberAccountResult {
  personId: number;
  name: string | null;
  username: string | null;
  email: string | null;
  phone: string | null;
  phoneSecondary: string | null;
  status: MemberAccountStatus;
}

function requireMemberAccountResults(
  result: MemberAccountResult[] | PlanRestriction | SubscriptionInactive,
): MemberAccountResult[] {
  if (isPlanRestriction(result) || isSubscriptionInactive(result)) {
    throw new Error(result.message);
  }
  return result;
}

function memberAccountPayload(personIds: number[], options: MemberAccountCreateOptions) {
  return {
    personIds,
    preferredChannel: options.preferredChannel ?? 'EMAIL',
    attachGuide: options.attachGuide ?? true,
    attachTerms: options.attachTerms ?? false,
  };
}

export const memberApi = {
  getAccountCandidates: () =>
    ApiClient.get<MemberAccountResult[] | PlanRestriction | SubscriptionInactive>('/admin/members/accounts/candidates')
      .then(requireMemberAccountResults),
  createAccounts: (personIds: number[], options: MemberAccountCreateOptions = {}) =>
    ApiClient.post<MemberAccountResult[] | PlanRestriction | SubscriptionInactive>(
      '/admin/members/accounts', memberAccountPayload(personIds, options))
      .then(requireMemberAccountResults),
  /** Re-sends a fresh activation link to members that already have an account. */
  resendAccounts: (personIds: number[], options: MemberAccountCreateOptions = {}) =>
    ApiClient.post<MemberAccountResult[] | PlanRestriction | SubscriptionInactive>(
      '/admin/members/accounts/resend', memberAccountPayload(personIds, options))
      .then(requireMemberAccountResults),
  getAll: (queryParams?: string) => {
    const url = queryParams ? `/persons?${queryParams}` : '/persons';
    return ApiClient.get(url);
  },
  getAllAdmin: async (queryParams?: string) => {
    const url = queryParams ? `/admin/members?${queryParams}` : '/admin/members';
    const data = await ApiClient.get<any>(url);
    return Array.isArray(data) ? data : (Array.isArray(data?.content) ? data.content : []);
  },
  getPaged: (params: {
    page?: number;
    size?: number;
    search?: string;
    sortBy?: string;
    direction?: string;
    filters?: MemberFilterCriteria;
  }) => {
    const searchParams = new URLSearchParams();
    if (params.page !== undefined) searchParams.set('page', String(params.page));
    if (params.size !== undefined) searchParams.set('size', String(params.size));
    if (params.search) searchParams.set('search', params.search);
    if (params.sortBy) searchParams.set('sortBy', params.sortBy);
    if (params.direction) searchParams.set('direction', params.direction);
    const f = params.filters;
    if (f) {
      if (f.firstName?.trim()) searchParams.set('firstName', f.firstName.trim());
      if (f.lastName?.trim()) searchParams.set('lastName', f.lastName.trim());
      if (f.email?.trim()) searchParams.set('email', f.email.trim());
      if (f.phone?.trim()) searchParams.set('phone', f.phone.trim());
      if (f.statuses?.length) f.statuses.forEach(s => searchParams.append('statuses', s));
      if (f.gender) searchParams.set('gender', f.gender);
      if (f.minAge !== undefined) searchParams.set('minAge', String(f.minAge));
      if (f.maxAge !== undefined) searchParams.set('maxAge', String(f.maxAge));
      if (f.hasEmail !== undefined) searchParams.set('hasEmail', String(f.hasEmail));
      if (f.hasPhone !== undefined) searchParams.set('hasPhone', String(f.hasPhone));
      if (f.groupIds?.length) f.groupIds.forEach(g => searchParams.append('groupIds', String(g)));
      if (f.joinedFrom) searchParams.set('joinedFrom', f.joinedFrom);
      if (f.joinedTo) searchParams.set('joinedTo', f.joinedTo);
    }
    return ApiClient.get<PageResponse<PersonSearchResult>>(`/persons/page?${searchParams.toString()}`);
  },
  getStats: () => ApiClient.get<{ total: number; active: number }>('/persons/stats'),
  getById: (id: string) => ApiClient.get(`/admin/members/${id}`),
  search: (keyword: string) => ApiClient.get<any[]>(`/persons/search?q=${encodeURIComponent(keyword)}`),
  create: (data: any) => ApiClient.post('/persons', data),
  update: (id: string, data: any) => ApiClient.put(`/admin/members/${id}`, data),
  delete: (id: string) => ApiClient.delete(`/persons/${id}`),
  getAgeDistribution: () => ApiClient.get('/genealogy/age-distribution'),
  getGenderDistribution: () => ApiClient.get('/genealogy/gender-breakdown'),
  getAgeGenderDistribution: (): Promise<AgeGenderBucket[]> => ApiClient.get('/genealogy/age-gender-distribution'),
};

// Payment Statistics API (for dashboard charts)
export interface PaymentMonthlySummaryDTO {
  month: string;        // "yyyy-MM", e.g. "2026-01"
  currencyCode: string; // e.g. "SRD"
  total: number;
}

export const paymentStatsApi = {
  getIncomeByType: (year: number): Promise<Record<string, number>> =>
    ApiClient.get(`/contributions/payments/stats/income-by-type?year=${year}`),
  getPaymentYears: (): Promise<number[]> =>
    ApiClient.get('/contributions/payments/stats/years'),
  getMonthlySummary: (year: number): Promise<PaymentMonthlySummaryDTO[]> =>
    ApiClient.get(`/contributions/payments/monthly-summary?year=${year}`),
};

// Member Portal API
export const portalApi = {
  getProfile: () => ApiClient.get('/member/profile'),
};

// Profile Image API — all images served through backend (no direct MinIO URLs)
export const profileImageApi = {
  /** Upload (or replace) the current user's own profile image */
  uploadMy: (file: File) =>
    ApiClient.uploadFile<{ message: string; imageUrl: string }>('/profile-image/me', file),
  /** Get the URL path for the current user's profile image */
  getMyUrl: () => '/api/profile-image/me',
  /** Delete the current user's profile image */
  deleteMy: () => ApiClient.delete('/profile-image/me'),
  /** Admin: upload profile image for any person */
  uploadForPerson: (personId: string | number, file: File) =>
    ApiClient.uploadFile<{ message: string; imageUrl: string }>(`/profile-image/persons/${personId}`, file),
  /** Get the URL path for any person's profile image */
  getPersonUrl: (personId: string | number) => `/api/profile-image/persons/${personId}`,
  /** Admin: delete profile image for any person */
  deleteForPerson: (personId: string | number) => ApiClient.delete(`/profile-image/persons/${personId}`),
};

// Genealogy/Relationship API
export const relationshipApi = {
  searchPersons: (query: string) => ApiClient.get(`/persons/search?q=${encodeURIComponent(query)}`),
  getRelationships: async (personId: number): Promise<RelationshipResponse[]> => {
    const response = await fetch(`${API_BASE_URL}/genealogy/persons/${personId}/relationships`, {
      method: 'GET',
      headers: {
        'Content-Type': 'application/json',
      },
    });
    if (!response.ok) {
      throw new Error('Failed to fetch relationships');
    }
    return response.json();
  },
  addRelationship: (personId: string, data: any) => ApiClient.post(`/genealogy/persons/${personId}/relationships`, data),
  removeRelationship: (personId: string, relationshipId: string) => ApiClient.delete(`/genealogy/persons/${personId}/relationships/${relationshipId}`),
};

// Person API
export const personApi = {
  markAsDeceased: (personId: string, data: { dateOfDeath: string }) => 
    ApiClient.put(`/persons/${personId}/deceased`, data),
};

// ── Report types ──────────────────────────────────────────────────
export interface CurrencyAmount {
  currencyCode: string;
  currencySymbol: string;
  amount: number;
}

export interface ContributionTypeColumn {
  id: number;
  code: string;
  name: string;
}

export interface PersonPaymentRow {
  personId: number;
  lastName: string;
  firstName: string;
  /** contributionTypeId → list of CurrencyAmount */
  amounts: Record<number, CurrencyAmount[]>;
  totals: CurrencyAmount[];
}

export interface PaymentSummaryReport {
  year: number;
  contributionTypes: ContributionTypeColumn[];
  rows: PersonPaymentRow[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ContributionTotalRow {
  contributionTypeId: number;
  contributionTypeCode: string;
  contributionTypeName: string;
  totals: { currencyCode: string; amount: number }[];
}

export interface ContributionTotalReport {
  year: number;
  currencies: string[];
  rows: ContributionTotalRow[];
  grandTotals: { currencyCode: string; amount: number }[];
}

export interface MemberDirectoryRow {
  personId: number;
  firstName: string;
  lastName: string;
  familyNumber: string | null;
  gender: string | null;
  dateOfBirth: string | null;
  dateOfDeath: string | null;
  age: number | null;
  address: string | null;
  phone: string | null;
  idNumber: string | null;
  email: string | null;
  civilState: string | null;
}

export interface MemberDirectoryFamilyGroup {
  groupKey: string;
  familyNumber: string | null;
  familyLabel: string;
  memberCount: number;
  members: MemberDirectoryRow[];
}

export interface MemberDirectoryReport {
  totalMembers: number;
  totalFamilies: number;
  aliveMembers: number;
  deceasedMembers: number;
  families: MemberDirectoryFamilyGroup[];
  rows: MemberDirectoryRow[];
}

// Report API
export const reportApi = {
  getPaymentSummary: (year: number, locale: string = 'en', page: number = 0, size: number = 20): Promise<PaymentSummaryReport> =>
    ApiClient.get(`/reports/payment-summary?year=${year}&locale=${encodeURIComponent(locale)}&page=${page}&size=${size}`),
  /** Fetch ALL rows (no pagination) for export purposes */
  getPaymentSummaryAll: (year: number, locale: string = 'en'): Promise<PaymentSummaryReport> =>
    ApiClient.get(`/reports/payment-summary?year=${year}&locale=${encodeURIComponent(locale)}&page=0&size=0`),
  getContributionTotals: (year: number, locale: string = 'en'): Promise<ContributionTotalReport> =>
    ApiClient.get(`/reports/contribution-totals?year=${year}&locale=${encodeURIComponent(locale)}`),
  getMemberDirectory: (): Promise<MemberDirectoryReport> =>
    ApiClient.get('/reports/member-directory'),
};

// ── Subscription / Plan types ──────────────────────────────────────────────
export interface FeatureDefinitionDTO {
  featureKey: string;
  displayLabel: string;
  sortOrder: number;
  featureType: 'ALWAYS_ON' | 'BOOLEAN' | 'LIMIT' | 'PRO_ONLY';
}

export interface PlanEntitlementDTO {
  id?: number;
  featureKey: string;
  enabled: boolean;
  limitValue: number | null;
  displayLabel?: string;
  sortOrder?: number;
}

export interface SubscriptionPlanDTO {
  id: number;
  code: string;
  name: string;
  description: string | null;
  monthlyPrice: number;
  yearlyPrice: number;
  isActive: boolean;
  entitlements: PlanEntitlementDTO[];
}

export interface OrganizationSubscriptionDTO {
  id: number;
  organizationId: number;
  plan: SubscriptionPlanDTO;
  status: string;
  billingCycle: string;
  startsAt: string;
  endsAt: string | null;
  canceledAt: string | null;
  nextDueDate: string | null;
  graceEndDate: string | null;
  readOnlyDate: string | null;
  lockDate: string | null;
  lastPaymentDate: string | null;
  billingEnabled?: boolean;
}

export interface SubscriptionInvoiceDTO {
  id: number;
  organizationId: number;
  organizationName?: string;
  subscriptionId: number;
  planName?: string;
  amount: number;
  currency: string;
  issueDate: string;
  dueDate: string;
  periodStart: string;
  periodEnd: string;
  status: 'PENDING' | 'PAID' | 'OVERDUE';
  paidAt: string | null;
  notes: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SubscriptionPaymentDTO {
  id: number;
  organizationId: number;
  invoiceId: number;
  amount: number;
  currency: string;
  paymentDate: string;
  paymentMethod: string | null;
  reference: string | null;
  createdAt: string;
}

export interface RecordSubscriptionPaymentRequest {
  amount: number;
  currency?: string;
  paymentMethod?: string;
  reference?: string;
}

export interface CreateSubscriptionRequest {
  organizationId: number;
  planCode: string;
  billingCycle: string;
  startsAt?: string;
  endsAt?: string;
  autoRenew?: boolean;
  billingEnabled?: boolean;
}

export interface CreateSubscriptionPlanEntitlementInput {
  featureKey: string;
  enabled: boolean;
  limitValue?: number | null;
}

export interface CreateSubscriptionPlanRequest {
  code: string;
  name: string;
  description?: string;
  monthlyPrice: number;
  yearlyPrice: number;
  isActive?: boolean;
  entitlements?: CreateSubscriptionPlanEntitlementInput[];
}

export interface UpdateSubscriptionPlanRequest {
  name: string;
  description?: string;
  monthlyPrice: number;
  yearlyPrice: number;
  isActive: boolean;
  entitlements?: CreateSubscriptionPlanEntitlementInput[];
}

export interface ChangeSubscriptionPlanRequest {
  planCode: string;
}

export interface ChangeSubscriptionPlanResultDTO {
  action: 'UPGRADE_IMMEDIATE' | 'DOWNGRADE_SCHEDULED' | 'UPGRADE_PREVIEW' | 'DOWNGRADE_PREVIEW';
  message: string;
  amountDueNow: number;
  remainingDays: number;
  effectiveAt: string;
  subscription: OrganizationSubscriptionDTO;
}

// Subscription API
export const subscriptionApi = {
  getCurrent: (): Promise<OrganizationSubscriptionDTO | null> =>
    ApiClient.get('/subscription/current'),
  getPlans: (): Promise<SubscriptionPlanDTO[]> =>
    ApiClient.get('/subscription/plans'),
  getPlanByCode: (code: string): Promise<SubscriptionPlanDTO> =>
    ApiClient.get(`/subscription/plans/${code}`),
  createPlan: (data: CreateSubscriptionPlanRequest): Promise<SubscriptionPlanDTO> =>
    ApiClient.post('/admin/subscription/plans', data),
  updatePlan: (code: string, data: UpdateSubscriptionPlanRequest): Promise<SubscriptionPlanDTO> =>
    ApiClient.put(`/admin/subscription/plans/${code}`, data),
  deletePlan: (code: string): Promise<SubscriptionPlanDTO> =>
    ApiClient.put(`/admin/subscription/plans/${code}/deactivate`, {}),
  assign: (data: CreateSubscriptionRequest): Promise<OrganizationSubscriptionDTO> =>
    ApiClient.post('/admin/subscription', data),
  assignSimple: (data: { organizationId: number; planCode: string; billingCycle?: 'MONTHLY' | 'YEARLY' }): Promise<OrganizationSubscriptionDTO> =>
    ApiClient.post('/admin/subscription', {
      organizationId: data.organizationId,
      planCode: data.planCode,
      billingCycle: data.billingCycle ?? 'MONTHLY',
      autoRenew: true,
    }),
  changePlan: (data: ChangeSubscriptionPlanRequest): Promise<ChangeSubscriptionPlanResultDTO> =>
    ApiClient.post('/subscription/change-plan', data),
  choosePlan: (data: ChangeSubscriptionPlanRequest): Promise<OrganizationSubscriptionDTO> =>
    ApiClient.post('/subscription/choose-plan', data),
  previewPlanChange: (data: ChangeSubscriptionPlanRequest): Promise<ChangeSubscriptionPlanResultDTO> =>
    ApiClient.post('/subscription/change-plan/preview', data),
  updateStatus: (id: number, status: string): Promise<OrganizationSubscriptionDTO> =>
    ApiClient.put(`/admin/subscription/${id}/status`, { status }),
  updateBillingEnabled: (id: number, billingEnabled: boolean): Promise<OrganizationSubscriptionDTO> =>
    ApiClient.patch(`/admin/subscription/${id}/billing-enabled`, { billingEnabled }),
  getInvoices: (): Promise<SubscriptionInvoiceDTO[]> =>
    ApiClient.get('/subscription/invoices'),
  getInvoice: (id: number): Promise<SubscriptionInvoiceDTO> =>
    ApiClient.get(`/subscription/invoices/${id}`),
  downloadInvoicePdf: async (id: number): Promise<void> => {
    const blob = await ApiClient.getBlob(`/subscription/invoices/${id}/pdf`);
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `invoice-${id}.pdf`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  },
  recordPayment: (invoiceId: number, data: RecordSubscriptionPaymentRequest): Promise<SubscriptionPaymentDTO> =>
    ApiClient.post(`/admin/subscription/invoices/${invoiceId}/payment`, data),
  deleteInvoice: (invoiceId: number): Promise<void> =>
    ApiClient.delete(`/admin/subscription/invoices/${invoiceId}`),
  getFeatureDefinitions: (): Promise<FeatureDefinitionDTO[]> =>
    ApiClient.get('/subscription/features'),
};

