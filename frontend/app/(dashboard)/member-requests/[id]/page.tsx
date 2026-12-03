'use client';

import { useState, useEffect, useCallback } from 'react';
import { useParams, useRouter } from 'next/navigation';
import { useTranslation } from '@/lib/i18n/LanguageContext';
import { useAuth } from '@/lib/auth/AuthContext';
import { joinRequestApi, JoinRequestDTO } from '@/lib/joinRequestApi';
import ConfirmDialog from '@/components/ConfirmDialog';
import ToastNotification from '@/components/ToastNotification';
import CountrySelectWithFlags from '@/components/CountrySelectWithFlags';
import { ackLabel } from '@/lib/whatsappAck';
import PhoneInput, { parsePhoneNumber } from 'react-phone-number-input';
import { isValidPhoneNumber } from '@/lib/phoneValidation';
import type { Country } from 'react-phone-number-input';
import Link from 'next/link';

const STATUS_COLORS: Record<string, string> = {
  PENDING: 'bg-amber-100 text-amber-800',
  APPROVED: 'bg-emerald-100 text-emerald-800',
  REJECTED: 'bg-red-100 text-red-800',
};

const MESSAGE_STATUS_COLORS: Record<string, string> = {
  QUEUED: 'bg-amber-100 text-amber-800',
  SENT: 'bg-emerald-100 text-emerald-800',
  NOT_SENT: 'bg-red-100 text-red-800',
};

/** An error body is JSON; a short reason is what the admin needs to see. */
function reasonOf(error: unknown, fallback: string): string {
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

export default function MemberRequestDetailPage() {
  const { t } = useTranslation();
  const { can } = useAuth();
  const params = useParams();
  const router = useRouter();
  const id = Number(params.id);

  const [request, setRequest] = useState<JoinRequestDTO | null>(null);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [resending, setResending] = useState(false);
  const [toast, setToast] = useState<{ message: string; type: 'success' | 'error' } | null>(null);

  // Approve confirm
  const [showApproveConfirm, setShowApproveConfirm] = useState(false);
  // Set-password link returned when the applicant has no email address
  const [activationUrl, setActivationUrl] = useState<string | null>(null);
  const [activationCopied, setActivationCopied] = useState(false);

  // Reject flow
  const [showRejectConfirm, setShowRejectConfirm] = useState(false);
  const [rejectionReason, setRejectionReason] = useState('');

  // Contact correction (the approval message goes to this phone / email)
  const [showContactEditor, setShowContactEditor] = useState(false);
  const [contactEmail, setContactEmail] = useState('');
  const [contactPhone, setContactPhone] = useState('');
  const [contactSaving, setContactSaving] = useState(false);

  const fetchRequest = useCallback(async () => {
    setLoading(true);
    try {
      const data = await joinRequestApi.getById(id);
      setRequest(data);
    } catch {
      setToast({ message: t('member_requests.load_error'), type: 'error' });
    } finally {
      setLoading(false);
    }
  }, [id, t]);

  useEffect(() => {
    if (id) fetchRequest();
  }, [id, fetchRequest]);

  const handleApprove = async () => {
    setActionLoading(true);
    try {
      const result = await joinRequestApi.review(id, 'approve');
      setActivationUrl(result?.activationUrl ?? null);
      setActivationCopied(false);
      setToast({
        message: result?.messageStatus === 'NOT_SENT'
          ? t('member_requests.approved_but_not_sent', {
              reason: result?.messageError || t('member_requests.message_unknown_reason'),
            })
          : result?.messageStatus === 'QUEUED'
            ? t('member_requests.approved_and_queued')
            : t('member_requests.approved_success'),
        type: result?.messageStatus === 'NOT_SENT' ? 'error' : 'success',
      });
      setShowApproveConfirm(false);
      window.dispatchEvent(new Event('requests:updated'));
      fetchRequest();
    } catch {
      setToast({ message: t('member_requests.approve_error'), type: 'error' });
    } finally {
      setActionLoading(false);
    }
  };

  const copyActivationUrl = async () => {
    if (!activationUrl) return;
    try {
      await navigator.clipboard.writeText(activationUrl);
      setActivationCopied(true);
    } catch {
      setActivationCopied(false);
    }
  };

  const handleResend = async () => {
    setResending(true);
    try {
      const result = await joinRequestApi.resendMessage(id);
      setActivationUrl(result?.activationUrl ?? null);
      setActivationCopied(false);
      setToast({
        message: result?.messageStatus === 'NOT_SENT'
          ? t('member_requests.resend_failed', { reason: result?.messageError || t('member_requests.message_unknown_reason') })
          : t('member_requests.resend_success'),
        type: result?.messageStatus === 'NOT_SENT' ? 'error' : 'success',
      });
      fetchRequest();
    } catch {
      setToast({ message: t('member_requests.resend_error'), type: 'error' });
    } finally {
      setResending(false);
    }
  };

  const openContactEditor = () => {
    if (!request) return;
    setContactEmail(request.email ?? '');
    setContactPhone(/^\+\d+$/.test(request.phone ?? '') ? (request.phone as string) : '');
    setShowContactEditor(true);
  };

  const handleSaveContact = async () => {
    const email = contactEmail.trim();
    const phone = contactPhone.trim();
    if (!email && !phone) {
      setToast({ message: t('member_requests.edit_contact_required'), type: 'error' });
      return;
    }
    if (phone && !isValidPhoneNumber(phone)) {
      setToast({ message: t('member_requests.edit_contact_invalid_phone'), type: 'error' });
      return;
    }
    setContactSaving(true);
    try {
      await joinRequestApi.updateContact(id, { email: email || undefined, phone: phone || undefined });
      setShowContactEditor(false);
      setToast({ message: t('member_requests.edit_contact_saved'), type: 'success' });
      fetchRequest();
    } catch (error) {
      setToast({ message: reasonOf(error, t('member_requests.edit_contact_error')), type: 'error' });
    } finally {
      setContactSaving(false);
    }
  };

  const contactCountry = ((): Country | undefined => {
    const parsed = parsePhoneNumber(contactPhone || '');
    return parsed?.country || undefined;
  })();

  const handleReject = async () => {
    setActionLoading(true);
    try {
      await joinRequestApi.review(id, 'reject', rejectionReason || undefined);
      setToast({ message: t('member_requests.rejected_success'), type: 'success' });
      setShowRejectConfirm(false);
      window.dispatchEvent(new Event('requests:updated'));
      fetchRequest();
    } catch {
      setToast({ message: t('member_requests.reject_error'), type: 'error' });
    } finally {
      setActionLoading(false);
    }
  };

  const goBack = () => router.push('/member-requests');

  if (loading) {
    return (
      <div className="p-6 md:p-8 flex items-center justify-center py-24">
        <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-emerald-700" />
      </div>
    );
  }

  if (!request) {
    return (
      <div className="p-6 md:p-8">
        <button onClick={goBack} className="flex items-center gap-2 text-sm text-gray-500 hover:text-gray-700 mb-6">
          <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 19l-7-7 7-7" /></svg>
          {t('member_requests.back_to_list')}
        </button>
        <p className="text-gray-500 text-center py-12">{t('member_requests.load_error')}</p>
      </div>
    );
  }

  const initials = `${request.firstName[0] ?? ''}${request.lastName[0] ?? ''}`.toUpperCase();

  return (
    <div className="p-6 md:p-8 max-w-2xl">
      {/* Back button */}
      <button onClick={goBack} className="inline-flex items-center gap-1.5 text-sm text-gray-500 hover:text-emerald-700 mb-8 transition">
        <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 19l-7-7 7-7" /></svg>
        {t('member_requests.back_to_list')}
      </button>

      {/* Profile header card */}
      <div className="bg-white rounded-2xl border border-gray-200 shadow-sm p-6 mb-4">
        <div className="flex items-center gap-4">
          <div className="w-14 h-14 rounded-full bg-emerald-100 flex items-center justify-center shrink-0">
            <span className="text-emerald-700 text-lg font-bold">{initials}</span>
          </div>
          <div className="min-w-0 flex-1">
            <div className="flex flex-wrap items-center gap-3">
              <h1 className="text-xl font-bold text-charcoal">{request.firstName} {request.lastName}</h1>
              <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold ${STATUS_COLORS[request.status] || 'bg-gray-100 text-gray-700'}`}>
                {t(`member_requests.status_${request.status.toLowerCase()}`)}
              </span>
            </div>
            <p className="text-sm text-gray-500 mt-0.5">{request.email || request.phone}</p>
          </div>
          {can('join_request.manage') && (
            <button
              onClick={openContactEditor}
              className="shrink-0 px-3 py-1.5 text-xs font-medium border border-gray-300 text-gray-700 rounded-lg hover:bg-gray-50 transition"
            >
              {t('member_requests.edit_contact')}
            </button>
          )}
        </div>

        <div className="mt-4 pt-4 border-t border-gray-100 flex items-center gap-1.5 text-xs text-gray-400">
          <svg className="w-3.5 h-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z" /></svg>
          {t('member_requests.col_date')}: {new Date(request.submittedAt).toLocaleString()}
        </div>
      </div>

      {/* Details card */}
      <div className="bg-white rounded-2xl border border-gray-200 shadow-sm overflow-hidden mb-4">
        <div className="px-6 py-4 border-b border-gray-100">
          <h2 className="text-base font-semibold text-charcoal">{t('member_requests.detail_title')}</h2>
        </div>

        <div>
          {/* Personal */}
          <div className="px-6 py-4 grid grid-cols-1 sm:grid-cols-2 gap-y-4 gap-x-8">
            <DetailField label={t('member_requests.col_name')} value={`${request.firstName} ${request.lastName}`} />
            {request.gender && <DetailField label={t('register_member.gender')} value={request.gender} />}
            {request.dateOfBirth && <DetailField label={t('register_member.date_of_birth')} value={request.dateOfBirth} />}
            {request.idNumber && <DetailField label={t('register_member.id_number')} value={request.idNumber} />}
          </div>

          {/* Contact */}
          {(request.phone || request.email) && (
            <div>
              <div className="px-6">
                <div className="border-t border-gray-100" />
              </div>
              <div className="px-6 py-4 grid grid-cols-1 sm:grid-cols-2 gap-y-4 gap-x-8">
                {request.email && <DetailField label={t('member_requests.col_email')} value={request.email} />}
                {request.phone && <DetailField label={t('register_member.phone')} value={request.phone} />}
              </div>
            </div>
          )}

          {/* Address */}
          {(request.address || request.city || request.postalCode || request.country) && (
            <div>
              <div className="px-6">
                <div className="border-t border-gray-100" />
              </div>
              <div className="px-6 py-4 grid grid-cols-1 sm:grid-cols-2 gap-y-4 gap-x-8">
                {request.address && <DetailField label={t('register_member.address')} value={request.address} />}
                {request.city && <DetailField label={t('register_member.city')} value={request.city} />}
                {request.postalCode && <DetailField label={t('register_member.postal_code')} value={request.postalCode} />}
                {request.country && <DetailField label={t('register_member.country')} value={request.country} />}
              </div>
            </div>
          )}

          {(request.termsVersionNumber || request.termsAcceptedAt || request.termsTitle) && (
            <div>
              <div className="px-6">
                <div className="border-t border-gray-100" />
              </div>
              <div className="px-6 py-4 grid grid-cols-1 sm:grid-cols-2 gap-y-4 gap-x-8">
                {request.termsTitle && <DetailField label={t('member_requests.terms_title')} value={request.termsTitle} />}
                {request.termsVersionNumber && <DetailField label={t('member_requests.terms_version')} value={t('member_requests.terms_version_value', { version: String(request.termsVersionNumber) })} />}
                {request.termsAcceptedAt && <DetailField label={t('member_requests.terms_accepted_at')} value={new Date(request.termsAcceptedAt).toLocaleString()} />}
              </div>
            </div>
          )}
        </div>

        {/* Review info */}
        {request.reviewedBy && (
          <div className="border-t border-gray-100">
            <div className="px-6 pt-4 pb-1">
              <h3 className="text-sm font-semibold text-gray-500">{t('member_requests.review_info')}</h3>
            </div>
            <div className="px-6 pb-4 grid grid-cols-1 sm:grid-cols-2 gap-y-4 gap-x-8 mt-3">
              <DetailField label={t('member_requests.reviewed_by')} value={request.reviewedBy} />
              {request.reviewedAt && <DetailField label={t('member_requests.reviewed_at')} value={new Date(request.reviewedAt).toLocaleString()} />}
              {request.rejectionReason && (
                <div className="sm:col-span-2">
                  <DetailField label={t('member_requests.rejection_reason')} value={request.rejectionReason} />
                </div>
              )}
            </div>
          </div>
        )}
      </div>

      {/* Message that announced the decision */}
      {request.status !== 'PENDING' && (
        <div className="bg-white rounded-2xl border border-gray-200 shadow-sm p-6 mb-4">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h2 className="text-base font-semibold text-charcoal">{t('member_requests.message_title')}</h2>
              <p className="text-sm text-gray-500 mt-0.5">{t('member_requests.message_hint')}</p>
            </div>
            <div className="flex gap-2 shrink-0">
              {request.messageChannel && (
                <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold bg-gray-100 text-gray-700">
                  {t(`member_requests.message_channel_${request.messageChannel.toLowerCase()}`)}
                </span>
              )}
              {request.messageStatus && (
                <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold ${MESSAGE_STATUS_COLORS[request.messageStatus] || 'bg-gray-100 text-gray-700'}`}>
                  {t(`member_requests.message_status_${request.messageStatus.toLowerCase()}`)}
                </span>
              )}
            </div>
          </div>

          {!request.messageStatus && (
            <p className="mt-3 text-sm text-amber-900 bg-amber-50 border border-amber-200 rounded-lg px-3 py-2">
              {t('member_requests.message_not_recorded')}
            </p>
          )}

          {request.messageStatus === 'QUEUED' && (
            <p className="mt-3 text-sm text-amber-900 bg-amber-50 border border-amber-200 rounded-lg px-3 py-2">
              {t('member_requests.message_queued_hint')}
            </p>
          )}

          {request.messageStatus === 'SENT' && request.messageChannel === 'WHATSAPP' && (
            <p className="mt-3 text-sm text-emerald-900 bg-emerald-50 border border-emerald-200 rounded-lg px-3 py-2">
              {t('member_requests.message_sent_whatsapp_hint')}
              {(() => {
                const ack = ackLabel(request.messageAck);
                return ack ? (
                  <span className="block mt-1 font-medium">{t(ack.key)}</span>
                ) : null;
              })()}
            </p>
          )}

          {request.messageError && (
            <p className={`mt-3 text-sm rounded-lg px-3 py-2 break-words ${
              request.messageStatus === 'NOT_SENT'
                ? 'text-red-700 bg-red-50 border border-red-200'
                : 'text-amber-900 bg-amber-50 border border-amber-200'
            }`}>
              {request.messageError}
            </p>
          )}

          <div className="mt-4 flex flex-wrap items-center gap-3">
            {request.messageAt && (
              <span className="text-xs text-gray-400">{new Date(request.messageAt).toLocaleString()}</span>
            )}
            {request.messageChannel === 'WHATSAPP' && (
              <Link href="/whatsapp" className="text-xs font-medium text-emerald-700 hover:underline">
                {t('member_requests.message_open_queue')}
              </Link>
            )}
            {can('join_request.manage') && (
              <button
                onClick={handleResend}
                disabled={resending}
                className="ml-auto px-4 py-2 text-sm font-medium bg-white border border-emerald-300 text-emerald-700 rounded-lg hover:bg-emerald-50 disabled:opacity-50 transition"
              >
                {resending ? t('common.loading') : t('member_requests.resend')}
              </button>
            )}
          </div>
        </div>
      )}

      {/* Actions */}
      {request.status === 'PENDING' && (
        <div className="flex gap-3">
          <button
            onClick={() => setShowApproveConfirm(true)}
            className="flex items-center gap-2 px-6 py-2.5 bg-emerald-600 text-white rounded-xl font-medium hover:bg-emerald-700 active:scale-95 transition"
          >
            <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M5 13l4 4L19 7" /></svg>
            {t('member_requests.approve')}
          </button>
          <button
            onClick={() => { setRejectionReason(''); setShowRejectConfirm(true); }}
            className="flex items-center gap-2 px-6 py-2.5 bg-white border border-red-200 text-red-600 rounded-xl font-medium hover:bg-red-50 active:scale-95 transition"
          >
            <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" /></svg>
            {t('member_requests.reject')}
          </button>
        </div>
      )}

      {/* Manual activation link (applicant has no email address) */}
      {activationUrl && (
        <div className="rounded-2xl border border-amber-200 bg-amber-50 p-4 mb-4">
          <h3 className="text-sm font-semibold text-amber-900 mb-1">{t('member_requests.activation_link_title')}</h3>
          <p className="text-sm text-amber-800 mb-3">{t('member_requests.activation_link_hint')}</p>
          <div className="flex flex-col sm:flex-row gap-2">
            <input
              readOnly
              value={activationUrl}
              onFocus={(e) => e.currentTarget.select()}
              className="flex-1 min-w-0 px-3 py-2 text-xs bg-white border border-amber-200 rounded-lg text-gray-700"
            />
            <button
              onClick={copyActivationUrl}
              className="px-4 py-2 text-sm font-medium bg-amber-600 text-white rounded-lg hover:bg-amber-700 transition"
            >
              {activationCopied ? t('common.copied') : t('common.copy')}
            </button>
          </div>
        </div>
      )}

      {/* Approve confirm dialog */}
      <ConfirmDialog
        open={showApproveConfirm}
        title={t('member_requests.approve_confirm_title')}
        message={t('member_requests.approve_confirm_message')}
        confirmLabel={actionLoading ? t('common.loading') : t('member_requests.approve')}
        cancelLabel={t('common.cancel')}
        variant="default"
        onConfirm={handleApprove}
        onCancel={() => setShowApproveConfirm(false)}
      />

      {/* Reject modal (with reason textarea) */}
      {showRejectConfirm && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/40">
          <div className="bg-white rounded-2xl shadow-2xl w-full max-w-md p-6">
            <h2 className="text-lg font-bold text-charcoal mb-2">{t('member_requests.reject_confirm_title')}</h2>
            <p className="text-gray-600 text-sm mb-4">{t('member_requests.reject_confirm_message')}</p>
            <div className="mb-4">
              <label className="block text-sm font-medium text-charcoal mb-1">{t('member_requests.rejection_reason_label')}</label>
              <textarea
                value={rejectionReason}
                onChange={(e) => setRejectionReason(e.target.value)}
                rows={3}
                className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:ring-2 focus:ring-red-400 focus:border-transparent transition text-sm"
                placeholder={t('member_requests.rejection_reason_placeholder')}
              />
            </div>
            <div className="flex gap-3">
              <button
                onClick={() => setShowRejectConfirm(false)}
                className="flex-1 border border-gray-300 text-gray-700 py-2 rounded-lg font-medium hover:bg-gray-50 transition"
              >
                {t('common.cancel')}
              </button>
              <button
                onClick={handleReject}
                disabled={actionLoading}
                className="flex-1 bg-red-600 text-white py-2 rounded-lg font-medium hover:bg-red-700 transition disabled:opacity-50"
              >
                {actionLoading ? t('common.loading') : t('member_requests.reject')}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Contact correction modal */}
      {showContactEditor && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/40">
          <div className="bg-white rounded-2xl shadow-2xl w-full max-w-md p-6">
            <h2 className="text-lg font-bold text-charcoal mb-2">{t('member_requests.edit_contact_title')}</h2>
            <p className="text-gray-600 text-sm mb-4">{t('member_requests.edit_contact_hint')}</p>

            <div className="space-y-4">
              <div>
                <label className="block text-sm font-medium text-charcoal mb-1">
                  {t('member_requests.edit_contact_email')}
                </label>
                <input
                  type="email"
                  value={contactEmail}
                  onChange={(e) => setContactEmail(e.target.value)}
                  className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:ring-2 focus:ring-emerald-400 focus:border-transparent text-sm"
                />
              </div>
              <div>
                <label className="block text-sm font-medium text-charcoal mb-1">
                  {t('member_requests.edit_contact_phone')}
                </label>
                <PhoneInput
                  international
                  value={contactPhone || undefined}
                  onChange={(value) => setContactPhone(value ?? '')}
                  defaultCountry={contactCountry}
                  countrySelectComponent={CountrySelectWithFlags}
                  placeholder={t('register_member.phone_placeholder')}
                  className="phone-field w-full px-3 py-2 border border-gray-300 rounded-lg focus-within:ring-2 focus-within:ring-emerald-400"
                />
                {request.phone && !/^\+\d+$/.test(request.phone) && (
                  <p className="mt-1 text-xs text-amber-700">
                    {t('member_requests.edit_contact_legacy_phone', { phone: request.phone })}
                  </p>
                )}
              </div>
            </div>

            <div className="flex gap-3 mt-6">
              <button
                onClick={() => setShowContactEditor(false)}
                className="flex-1 border border-gray-300 text-gray-700 py-2 rounded-lg font-medium hover:bg-gray-50 transition"
              >
                {t('common.cancel')}
              </button>
              <button
                onClick={handleSaveContact}
                disabled={contactSaving}
                className="flex-1 bg-emerald-600 text-white py-2 rounded-lg font-medium hover:bg-emerald-700 transition disabled:opacity-50"
              >
                {contactSaving ? t('common.loading') : t('member_requests.edit_contact_save')}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Toast */}
      {toast && (
        <ToastNotification
          message={toast.message}
          type={toast.type}
          onClose={() => setToast(null)}
        />
      )}
    </div>
  );
}

function DetailField({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div>
      <dt className="text-sm font-medium text-gray-500 mb-1">{label}</dt>
      <dd className="text-gray-900">{value}</dd>
    </div>
  );
}
