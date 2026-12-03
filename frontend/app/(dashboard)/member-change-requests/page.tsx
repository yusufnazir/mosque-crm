'use client';

import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from '@/lib/i18n/LanguageContext';
import { useDateFormat } from '@/lib/DateFormatContext';
import { useAuth } from '@/lib/auth/AuthContext';
import ConfirmDialog from '@/components/ConfirmDialog';
import ToastNotification from '@/components/ToastNotification';
import {
  memberChangeApi,
  extractChangeApiError,
  type FamilyLinkRequestDTO,
  type PersonChangeRequestDTO,
} from '@/lib/memberChangeApi';

type Tab = 'profile' | 'family';
type StatusFilter = 'PENDING' | 'APPROVED' | 'REJECTED' | 'ALL';

const STATUS_STYLES: Record<string, string> = {
  PENDING: 'bg-amber-100 text-amber-800',
  APPROVED: 'bg-emerald-100 text-emerald-800',
  REJECTED: 'bg-red-100 text-red-800',
};

interface FieldDef {
  key: string;
  current: keyof PersonChangeRequestDTO;
  proposed: keyof PersonChangeRequestDTO;
}

const PROFILE_FIELDS: FieldDef[] = [
  { key: 'firstName', current: 'currentFirstName', proposed: 'firstName' },
  { key: 'lastName', current: 'currentLastName', proposed: 'lastName' },
  { key: 'gender', current: 'currentGender', proposed: 'gender' },
  { key: 'dateOfBirth', current: 'currentDateOfBirth', proposed: 'dateOfBirth' },
  { key: 'email', current: 'currentEmail', proposed: 'email' },
  { key: 'phone', current: 'currentPhone', proposed: 'phone' },
  { key: 'phoneSecondary', current: 'currentPhoneSecondary', proposed: 'phoneSecondary' },
  { key: 'address', current: 'currentAddress', proposed: 'address' },
  { key: 'city', current: 'currentCity', proposed: 'city' },
  { key: 'country', current: 'currentCountry', proposed: 'country' },
  { key: 'postalCode', current: 'currentPostalCode', proposed: 'postalCode' },
  { key: 'idNumber', current: 'currentIdNumber', proposed: 'idNumber' },
];

type Target = { kind: Tab; id: number; name: string };

export default function MemberChangeRequestsPage() {
  const { t } = useTranslation();
  const { formatDate } = useDateFormat();
  const { can } = useAuth();
  const canManage = can('member_request.manage');

  const [tab, setTab] = useState<Tab>('profile');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('PENDING');
  const [profileRequests, setProfileRequests] = useState<PersonChangeRequestDTO[]>([]);
  const [familyRequests, setFamilyRequests] = useState<FamilyLinkRequestDTO[]>([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [toast, setToast] = useState<{ message: string; type: 'success' | 'error' } | null>(null);

  const [approveTarget, setApproveTarget] = useState<Target | null>(null);
  const [rejectTarget, setRejectTarget] = useState<Target | null>(null);
  const [rejectionReason, setRejectionReason] = useState('');

  const fetchData = useCallback(async () => {
    setLoading(true);
    try {
      const status = statusFilter === 'ALL' ? undefined : statusFilter;
      const [profiles, families] = await Promise.all([
        memberChangeApi.listProfileChanges(status),
        memberChangeApi.listFamilyRequests(status),
      ]);
      setProfileRequests(Array.isArray(profiles) ? profiles : []);
      setFamilyRequests(Array.isArray(families) ? families : []);
    } catch (error) {
      setToast({ message: extractChangeApiError(error, t('member_change_requests.load_error')), type: 'error' });
    } finally {
      setLoading(false);
    }
  }, [statusFilter, t]);

  useEffect(() => {
    fetchData();
  }, [fetchData]);

  const handleApprove = async () => {
    if (!approveTarget) return;
    setActionLoading(true);
    try {
      if (approveTarget.kind === 'profile') {
        await memberChangeApi.reviewProfileChange(approveTarget.id, 'approve');
      } else {
        await memberChangeApi.reviewFamilyRequest(approveTarget.id, 'approve');
      }
      setToast({ message: t('member_change_requests.approved_success'), type: 'success' });
      setApproveTarget(null);
      await fetchData();
    } catch (error) {
      setToast({ message: extractChangeApiError(error, t('member_change_requests.approve_error')), type: 'error' });
    } finally {
      setActionLoading(false);
    }
  };

  const handleReject = async () => {
    if (!rejectTarget) return;
    setActionLoading(true);
    try {
      const reason = rejectionReason.trim() || undefined;
      if (rejectTarget.kind === 'profile') {
        await memberChangeApi.reviewProfileChange(rejectTarget.id, 'reject', reason);
      } else {
        await memberChangeApi.reviewFamilyRequest(rejectTarget.id, 'reject', reason);
      }
      setToast({ message: t('member_change_requests.rejected_success'), type: 'success' });
      setRejectTarget(null);
      setRejectionReason('');
      await fetchData();
    } catch (error) {
      setToast({ message: extractChangeApiError(error, t('member_change_requests.reject_error')), type: 'error' });
    } finally {
      setActionLoading(false);
    }
  };

  const statusLabel = (status: string) => {
    if (status === 'APPROVED') return t('member_change_requests.status_approved');
    if (status === 'REJECTED') return t('member_change_requests.status_rejected');
    return t('member_change_requests.status_pending');
  };

  const display = (value: unknown) => {
    if (value === null || value === undefined || value === '') return '—';
    return String(value);
  };

  const rows = tab === 'profile' ? profileRequests : familyRequests;

  return (
    <div className="p-8">
      {toast && (
        <ToastNotification message={toast.message} type={toast.type} onClose={() => setToast(null)} />
      )}

      <div className="mb-6">
        <h1 className="text-2xl font-bold text-charcoal">{t('member_change_requests.title')}</h1>
        <p className="text-gray-600 mt-1">{t('member_change_requests.subtitle')}</p>
      </div>

      {/* Type tabs */}
      <div className="flex gap-2 mb-4 border-b border-stone-200">
        <button
          onClick={() => setTab('profile')}
          className={`px-4 py-2 font-medium transition-colors ${
            tab === 'profile'
              ? 'text-emerald-700 border-b-2 border-emerald-700'
              : 'text-stone-600 hover:text-stone-900'
          }`}
        >
          {t('member_change_requests.tab_profile')}
          {profileRequests.length > 0 && (
            <span className="ml-2 text-xs bg-stone-100 text-stone-600 rounded-full px-2 py-0.5">
              {profileRequests.length}
            </span>
          )}
        </button>
        <button
          onClick={() => setTab('family')}
          className={`px-4 py-2 font-medium transition-colors ${
            tab === 'family'
              ? 'text-emerald-700 border-b-2 border-emerald-700'
              : 'text-stone-600 hover:text-stone-900'
          }`}
        >
          {t('member_change_requests.tab_family')}
          {familyRequests.length > 0 && (
            <span className="ml-2 text-xs bg-stone-100 text-stone-600 rounded-full px-2 py-0.5">
              {familyRequests.length}
            </span>
          )}
        </button>
      </div>

      {/* Status filter */}
      <div className="flex flex-wrap gap-2 mb-5">
        {(['PENDING', 'APPROVED', 'REJECTED', 'ALL'] as StatusFilter[]).map((status) => (
          <button
            key={status}
            onClick={() => setStatusFilter(status)}
            className={`px-3 py-1.5 text-sm rounded-full border transition ${
              statusFilter === status
                ? 'bg-emerald-700 text-white border-emerald-700'
                : 'bg-white text-stone-600 border-stone-300 hover:bg-stone-50'
            }`}
          >
            {status === 'PENDING'
              ? t('member_change_requests.tab_pending')
              : status === 'APPROVED'
                ? t('member_change_requests.tab_approved')
                : status === 'REJECTED'
                  ? t('member_change_requests.tab_rejected')
                  : t('member_change_requests.tab_all')}
          </button>
        ))}
      </div>

      {loading ? (
        <div className="bg-white rounded-lg shadow p-10 text-center text-gray-500">
          {t('common.loading')}
        </div>
      ) : rows.length === 0 ? (
        <div className="bg-white rounded-lg shadow p-10 text-center text-gray-500">
          {t('member_change_requests.empty')}
        </div>
      ) : (
        <div className="space-y-4">
          {tab === 'profile'
            ? profileRequests.map((request) => (
                <div key={`profile-${request.id}`} className="bg-white rounded-lg shadow p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <p className="font-semibold text-charcoal">{request.memberName || display(request.personId)}</p>
                      <p className="text-sm text-gray-500">{request.memberEmail || '—'}</p>
                    </div>
                    <div className="flex items-center gap-3">
                      <span className="text-xs text-gray-500">{formatDate(request.submittedAt)}</span>
                      <span className={`inline-block px-2 py-0.5 text-xs font-medium rounded-full ${STATUS_STYLES[request.status] || 'bg-stone-100 text-stone-700'}`}>
                        {statusLabel(request.status)}
                      </span>
                    </div>
                  </div>

                  <div className="mt-3 overflow-x-auto">
                    <table className="min-w-full text-sm">
                      <thead>
                        <tr className="text-left text-xs uppercase text-gray-500 border-b border-stone-200">
                          <th className="py-1.5 pr-4">{t('member_change_requests.col_field')}</th>
                          <th className="py-1.5 pr-4">{t('member_change_requests.col_current')}</th>
                          <th className="py-1.5">{t('member_change_requests.col_proposed')}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {PROFILE_FIELDS.filter((field) => request.changedFields?.includes(field.key)).map((field) => (
                          <tr key={field.key} className="border-b border-stone-100 last:border-0">
                            <td className="py-1.5 pr-4 text-stone-600">{t(`member_self_service.field_${field.key}`)}</td>
                            <td className="py-1.5 pr-4 text-stone-500 line-through">{display(request[field.current])}</td>
                            <td className="py-1.5 text-stone-900 font-medium">{display(request[field.proposed])}</td>
                          </tr>
                        ))}
                        {(!request.changedFields || request.changedFields.length === 0) && (
                          <tr>
                            <td colSpan={3} className="py-1.5 text-stone-500">{t('member_change_requests.no_changes')}</td>
                          </tr>
                        )}
                      </tbody>
                    </table>
                  </div>

                  {request.memberNote && (
                    <p className="mt-3 text-sm text-stone-700 bg-stone-50 rounded-lg px-3 py-2">
                      <span className="font-medium">{t('member_change_requests.member_note')}:</span> {request.memberNote}
                    </p>
                  )}

                  {request.status === 'REJECTED' && request.rejectionReason && (
                    <p className="mt-2 text-sm text-red-700">
                      <span className="font-medium">{t('member_change_requests.rejection_reason')}:</span> {request.rejectionReason}
                    </p>
                  )}

                  {request.status === 'PENDING' && canManage && (
                    <div className="mt-4 flex gap-2">
                      <button
                        onClick={() => setApproveTarget({ kind: 'profile', id: request.id, name: request.memberName || '' })}
                        className="px-4 py-2 text-sm bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition"
                      >
                        {t('member_change_requests.approve')}
                      </button>
                      <button
                        onClick={() => { setRejectionReason(''); setRejectTarget({ kind: 'profile', id: request.id, name: request.memberName || '' }); }}
                        className="px-4 py-2 text-sm bg-white text-red-700 border border-red-300 rounded-lg hover:bg-red-50 transition"
                      >
                        {t('member_change_requests.reject')}
                      </button>
                    </div>
                  )}
                </div>
              ))
            : familyRequests.map((request) => (
                <div key={`family-${request.id}`} className="bg-white rounded-lg shadow p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <p className="font-semibold text-charcoal">{request.requesterName || display(request.requesterPersonId)}</p>
                      <p className="text-sm text-gray-500">{request.requesterEmail || '—'}</p>
                    </div>
                    <div className="flex items-center gap-3">
                      <span className="text-xs text-gray-500">{formatDate(request.submittedAt)}</span>
                      <span className={`inline-block px-2 py-0.5 text-xs font-medium rounded-full ${STATUS_STYLES[request.status] || 'bg-stone-100 text-stone-700'}`}>
                        {statusLabel(request.status)}
                      </span>
                    </div>
                  </div>

                  <div className="mt-3 grid grid-cols-1 sm:grid-cols-2 gap-2 text-sm">
                    <div>
                      <span className="text-gray-500">{t('member_change_requests.requested_person')}: </span>
                      <span className="font-medium text-charcoal">{request.firstName} {request.lastName}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_dateOfBirth')}: </span>
                      <span className="text-charcoal">{display(request.dateOfBirth)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_gender')}: </span>
                      <span className="text-charcoal">{display(request.gender)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_idNumber')}: </span>
                      <span className="text-charcoal">{display(request.idNumber)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_email')}: </span>
                      <span className="text-charcoal break-all">{display(request.email)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_phone')}: </span>
                      <span className="text-charcoal">{display(request.phone)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_self_service.field_phoneSecondary')}: </span>
                      <span className="text-charcoal">{display(request.phoneSecondary)}</span>
                    </div>
                    <div>
                      <span className="text-gray-500">{t('member_change_requests.relationship')}: </span>
                      <span className="text-charcoal">
                        {request.relationshipType === 'SPOUSE'
                          ? t('member_self_service.relation_spouse')
                          : t('member_self_service.relation_child')}
                      </span>
                    </div>
                  </div>

                  <div className="mt-3">
                    <MatchBadge request={request} />
                  </div>

                  {request.memberNote && (
                    <p className="mt-3 text-sm text-stone-700 bg-stone-50 rounded-lg px-3 py-2">
                      <span className="font-medium">{t('member_change_requests.member_note')}:</span> {request.memberNote}
                    </p>
                  )}

                  {request.status === 'REJECTED' && request.rejectionReason && (
                    <p className="mt-2 text-sm text-red-700">
                      <span className="font-medium">{t('member_change_requests.rejection_reason')}:</span> {request.rejectionReason}
                    </p>
                  )}

                  {request.status === 'PENDING' && canManage && (
                    <div className="mt-4 flex gap-2">
                      <button
                        onClick={() => setApproveTarget({ kind: 'family', id: request.id, name: request.requesterName || '' })}
                        className="px-4 py-2 text-sm bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition"
                      >
                        {t('member_change_requests.approve')}
                      </button>
                      <button
                        onClick={() => { setRejectionReason(''); setRejectTarget({ kind: 'family', id: request.id, name: request.requesterName || '' }); }}
                        className="px-4 py-2 text-sm bg-white text-red-700 border border-red-300 rounded-lg hover:bg-red-50 transition"
                      >
                        {t('member_change_requests.reject')}
                      </button>
                    </div>
                  )}
                </div>
              ))}
        </div>
      )}

      <ConfirmDialog
        open={!!approveTarget}
        title={t('member_change_requests.approve_confirm_title')}
        message={
          approveTarget?.kind === 'family'
            ? t('member_change_requests.approve_family_confirm_message', { name: approveTarget.name })
            : t('member_change_requests.approve_profile_confirm_message', { name: approveTarget?.name || '' })
        }
        confirmLabel={t('member_change_requests.approve')}
        cancelLabel={t('common.cancel')}
        variant="default"
        confirmDisabled={actionLoading}
        onConfirm={handleApprove}
        onCancel={() => setApproveTarget(null)}
      />

      <ConfirmDialog
        open={!!rejectTarget}
        title={t('member_change_requests.reject_confirm_title')}
        message={
          <div className="space-y-2">
            <p>{t('member_change_requests.reject_confirm_message')}</p>
            <label className="block">
              <span className="block text-sm font-medium text-stone-700 mb-1">
                {t('member_change_requests.rejection_reason_label')}
              </span>
              <textarea
                rows={3}
                value={rejectionReason}
                onChange={(e) => setRejectionReason(e.target.value)}
                className="input"
                placeholder={t('member_change_requests.rejection_reason_placeholder')}
              />
            </label>
          </div>
        }
        confirmLabel={t('member_change_requests.reject')}
        cancelLabel={t('common.cancel')}
        variant="danger"
        confirmDisabled={actionLoading}
        onConfirm={handleReject}
        onCancel={() => { setRejectTarget(null); setRejectionReason(''); }}
      />
    </div>
  );
}

function MatchBadge({ request }: { request: FamilyLinkRequestDTO }) {
  const { t } = useTranslation();
  if (request.matchType === 'EXISTING_MEMBER') {
    return (
      <span className="inline-flex items-center gap-2 text-sm bg-emerald-50 text-emerald-800 border border-emerald-200 rounded-lg px-3 py-1.5">
        <span className="w-2 h-2 rounded-full bg-emerald-500" />
        {t('member_change_requests.match_existing', { name: request.matchedPersonName || '' })}
      </span>
    );
  }
  if (request.matchType === 'POSSIBLE_MATCH') {
    return (
      <span className="inline-flex items-center gap-2 text-sm bg-amber-50 text-amber-800 border border-amber-200 rounded-lg px-3 py-1.5">
        <span className="w-2 h-2 rounded-full bg-amber-500" />
        {t('member_change_requests.match_possible', { name: request.matchedPersonName || '' })}
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-2 text-sm bg-stone-100 text-stone-700 border border-stone-200 rounded-lg px-3 py-1.5">
      <span className="w-2 h-2 rounded-full bg-stone-400" />
      {t('member_change_requests.match_none')}
    </span>
  );
}
