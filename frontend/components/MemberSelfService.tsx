'use client';

import { useCallback, useEffect, useState } from 'react';
import { useTranslation } from '@/lib/i18n/LanguageContext';
import { useDateFormat } from '@/lib/DateFormatContext';
import ToastNotification from '@/components/ToastNotification';
import CountrySelectWithFlags from '@/components/CountrySelectWithFlags';
import DateInput from '@/components/DateInput';
import PhoneInput from 'react-phone-number-input';
import phoneLabelsEn from 'react-phone-number-input/locale/en.json';
import phoneLabelsNl from 'react-phone-number-input/locale/nl.json';
import {
  memberChangeApi,
  extractChangeApiError,
  type FamilyLinkRequestDTO,
  type PersonChangeRequestDTO,
} from '@/lib/memberChangeApi';
import type { Member } from '@/types';

interface Props {
  profile: Member;
}

type Mode = 'profile' | 'family' | null;

function toDateInput(value?: string | null): string {
  if (!value) return '';
  return value.length >= 10 ? value.substring(0, 10) : value;
}

function genderToOption(gender?: string | null): string {
  if (!gender) return '';
  const value = gender.toUpperCase();
  if (value === 'M' || value === 'MALE') return 'MALE';
  if (value === 'F' || value === 'V' || value === 'FEMALE') return 'FEMALE';
  return 'OTHER';
}

const STATUS_STYLES: Record<string, string> = {
  PENDING: 'bg-amber-100 text-amber-800',
  APPROVED: 'bg-emerald-100 text-emerald-800',
  REJECTED: 'bg-red-100 text-red-800',
};

const BLANK_FAMILY_FORM = {
  firstName: '',
  lastName: '',
  dateOfBirth: '',
  idNumber: '',
  gender: 'MALE',
  email: '',
  phone: '',
  phoneSecondary: '',
  relationshipType: 'CHILD' as 'CHILD' | 'SPOUSE',
  memberNote: '',
};

function familyFormFromRequest(request: FamilyLinkRequestDTO) {
  return {
    firstName: request.firstName || '',
    lastName: request.lastName || '',
    dateOfBirth: toDateInput(request.dateOfBirth),
    idNumber: request.idNumber || '',
    gender: request.gender || 'MALE',
    email: request.email || '',
    phone: request.phone || '',
    phoneSecondary: request.phoneSecondary || '',
    relationshipType: (request.relationshipType === 'SPOUSE' ? 'SPOUSE' : 'CHILD') as 'CHILD' | 'SPOUSE',
    memberNote: request.memberNote || '',
  };
}

export default function MemberSelfService({ profile }: Props) {
  const { t, language } = useTranslation();
  const { formatDate } = useDateFormat();
  const phoneLabels = language === 'nl' ? phoneLabelsNl : phoneLabelsEn;

  const [mode, setMode] = useState<Mode>(null);
  const [requestView, setRequestView] = useState<'open' | 'history'>('open');
  const [familyEditId, setFamilyEditId] = useState<number | null>(null);
  const [profileRequests, setProfileRequests] = useState<PersonChangeRequestDTO[]>([]);
  const [familyRequests, setFamilyRequests] = useState<FamilyLinkRequestDTO[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [toast, setToast] = useState<{ message: string; type: 'success' | 'error' } | null>(null);

  const [profileForm, setProfileForm] = useState({
    firstName: '',
    lastName: '',
    gender: '',
    dateOfBirth: '',
    email: '',
    phone: '',
    phoneSecondary: '',
    address: '',
    city: '',
    country: '',
    postalCode: '',
    idNumber: '',
    memberNote: '',
  });

  const [familyForm, setFamilyForm] = useState(BLANK_FAMILY_FORM);

  const loadRequests = useCallback(async () => {
    setLoading(true);
    try {
      const [profiles, families] = await Promise.all([
        memberChangeApi.getMyProfileChanges(),
        memberChangeApi.getMyFamilyRequests(),
      ]);
      setProfileRequests(Array.isArray(profiles) ? profiles : []);
      setFamilyRequests(Array.isArray(families) ? families : []);
    } catch {
      setProfileRequests([]);
      setFamilyRequests([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadRequests();
  }, [loadRequests]);

  const pendingProfileRequest = profileRequests.find((r) => r.status === 'PENDING') ?? null;
  const pendingFamilyRequests = familyRequests.filter((r) => r.status === 'PENDING');
  const pendingProfile = pendingProfileRequest !== null;

  // Reviewed requests (approved/rejected) are kept out of the default view and only
  // shown in the History tab.
  const matchesView = (status: string) =>
    requestView === 'open' ? status === 'PENDING' : status !== 'PENDING';
  const visibleProfileRequests = profileRequests.filter((r) => matchesView(r.status));
  const visibleFamilyRequests = familyRequests.filter((r) => matchesView(r.status));
  const openCount = profileRequests.filter((r) => r.status === 'PENDING').length
    + pendingFamilyRequests.length;
  const historyCount = (profileRequests.length + familyRequests.length) - openCount;

  const openProfileForm = () => {
    // Continue from the pending request when there is one, so the member edits what
    // they already proposed instead of starting from the saved person record.
    const source = pendingProfileRequest ?? profile;
    setProfileForm({
      firstName: source.firstName || '',
      lastName: source.lastName || '',
      gender: genderToOption(source.gender),
      dateOfBirth: toDateInput(source.dateOfBirth),
      email: source.email || '',
      phone: source.phone || '',
      phoneSecondary: source.phoneSecondary || '',
      address: source.address || '',
      city: source.city || '',
      country: source.country || '',
      postalCode: source.postalCode || '',
      idNumber: source.idNumber || '',
      memberNote: pendingProfileRequest?.memberNote || '',
    });
    setMode('profile');
  };

  const openFamilyForm = (request?: FamilyLinkRequestDTO) => {
    setFamilyEditId(request ? request.id : null);
    setFamilyForm(request ? familyFormFromRequest(request) : { ...BLANK_FAMILY_FORM });
    setMode('family');
  };

  const submitProfileChange = async (event: React.FormEvent) => {
    event.preventDefault();
    setSubmitting(true);
    try {
      await memberChangeApi.submitProfileChange({
        ...profileForm,
        dateOfBirth: profileForm.dateOfBirth || undefined,
      });
      setToast({ message: t('member_self_service.profile_submitted'), type: 'success' });
      setMode(null);
      await loadRequests();
    } catch (error) {
      setToast({ message: extractChangeApiError(error, t('member_self_service.profile_error')), type: 'error' });
    } finally {
      setSubmitting(false);
    }
  };

  const submitFamilyRequest = async (event: React.FormEvent) => {
    event.preventDefault();
    setSubmitting(true);
    try {
      const payload = { ...familyForm, idNumber: familyForm.idNumber || undefined };
      if (familyEditId) {
        // Updates the selected pending request; the backend starts a new request when the
        // admin already approved/rejected it while the member was editing.
        await memberChangeApi.updateFamilyRequest(familyEditId, payload);
        setToast({ message: t('member_self_service.family_updated'), type: 'success' });
      } else {
        await memberChangeApi.submitFamilyRequest(payload);
        setToast({ message: t('member_self_service.family_submitted'), type: 'success' });
      }
      setMode(null);
      setFamilyEditId(null);
      await loadRequests();
    } catch (error) {
      setToast({ message: extractChangeApiError(error, t('member_self_service.family_error')), type: 'error' });
    } finally {
      setSubmitting(false);
    }
  };

  const statusLabel = (status: string) => {
    if (status === 'APPROVED') return t('member_self_service.status_approved');
    if (status === 'REJECTED') return t('member_self_service.status_rejected');
    return t('member_self_service.status_pending');
  };

  return (
    <div className="mb-8">
      {toast && (
        <ToastNotification message={toast.message} type={toast.type} onClose={() => setToast(null)} />
      )}

      <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
        <div>
          <h2 className="text-xl font-semibold text-gray-900">{t('member_self_service.title')}</h2>
          <p className="text-sm text-gray-600">{t('member_self_service.subtitle')}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={openProfileForm}
            className="px-4 py-2 text-sm bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {t('member_self_service.edit_profile')}
          </button>
          <button
            type="button"
            onClick={() => openFamilyForm()}
            className="px-4 py-2 text-sm bg-white text-emerald-700 border border-emerald-600 rounded-lg hover:bg-emerald-50 transition disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {t('member_self_service.add_family')}
          </button>
        </div>
      </div>

      {pendingProfile && (
        <p className="mb-4 text-sm text-amber-700 bg-amber-50 border border-amber-200 rounded-lg px-3 py-2">
          {t('member_self_service.profile_pending_notice')}
        </p>
      )}
      {pendingFamilyRequests.length > 0 && (
        <p className="mb-4 text-sm text-amber-700 bg-amber-50 border border-amber-200 rounded-lg px-3 py-2">
          {t('member_self_service.family_pending_notice')}
        </p>
      )}

      <div className="mb-3 inline-flex rounded-lg border border-stone-200 bg-white p-0.5">
        <button
          type="button"
          onClick={() => setRequestView('open')}
          className={`px-3 py-1.5 text-sm rounded-md transition ${
            requestView === 'open' ? 'bg-emerald-700 text-white' : 'text-stone-600 hover:text-stone-900'
          }`}
        >
          {t('member_self_service.tab_open')} ({openCount})
        </button>
        <button
          type="button"
          onClick={() => setRequestView('history')}
          className={`px-3 py-1.5 text-sm rounded-md transition ${
            requestView === 'history' ? 'bg-emerald-700 text-white' : 'text-stone-600 hover:text-stone-900'
          }`}
        >
          {t('member_self_service.tab_history')} ({historyCount})
        </button>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 md:gap-6">
        {/* Profile change requests */}
        <div className="bg-white rounded-lg shadow p-4 md:p-5">
          <h3 className="font-semibold text-charcoal mb-3">{t('member_self_service.profile_requests')}</h3>
          {loading ? (
            <p className="text-sm text-gray-500">{t('common.loading')}</p>
          ) : visibleProfileRequests.length === 0 ? (
            <p className="text-sm text-gray-500">
              {requestView === 'open'
                ? t('member_self_service.no_open_profile_requests')
                : t('member_self_service.no_profile_history')}
            </p>
          ) : (
            <ul className="space-y-3">
              {visibleProfileRequests.map((request) => (
                <li key={`profile-${request.id}`} className="border border-stone-200 rounded-lg p-3">
                  <div className="flex items-center justify-between gap-2">
                    <span className={`inline-block px-2 py-0.5 text-xs font-medium rounded-full ${STATUS_STYLES[request.status] || 'bg-stone-100 text-stone-700'}`}>
                      {statusLabel(request.status)}
                    </span>
                    <span className="text-xs text-gray-500">{formatDate(request.submittedAt)}</span>
                  </div>
                  <p className="text-sm text-stone-700 mt-2">
                    {t('member_self_service.changed_fields', { count: String(request.changedFields?.length ?? 0) })}
                  </p>
                  {request.changedFields?.length > 0 && (
                    <p className="text-xs text-stone-500 mt-1 break-words">
                      {request.changedFields.map((field) => t(`member_self_service.field_${field}`)).join(', ')}
                    </p>
                  )}
                  {request.status === 'REJECTED' && request.rejectionReason && (
                    <p className="text-xs text-red-700 mt-2">
                      {t('member_self_service.rejection_reason')}: {request.rejectionReason}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>

        {/* Family link requests */}
        <div className="bg-white rounded-lg shadow p-4 md:p-5">
          <h3 className="font-semibold text-charcoal mb-3">{t('member_self_service.family_requests')}</h3>
          {loading ? (
            <p className="text-sm text-gray-500">{t('common.loading')}</p>
          ) : visibleFamilyRequests.length === 0 ? (
            <p className="text-sm text-gray-500">
              {requestView === 'open'
                ? t('member_self_service.no_open_family_requests')
                : t('member_self_service.no_family_history')}
            </p>
          ) : (
            <ul className="space-y-3">
              {visibleFamilyRequests.map((request) => (
                <li key={`family-${request.id}`} className="border border-stone-200 rounded-lg p-3">
                  <div className="flex items-center justify-between gap-2">
                    <span className={`inline-block px-2 py-0.5 text-xs font-medium rounded-full ${STATUS_STYLES[request.status] || 'bg-stone-100 text-stone-700'}`}>
                      {statusLabel(request.status)}
                    </span>
                    <span className="text-xs text-gray-500">{formatDate(request.submittedAt)}</span>
                  </div>
                  <p className="text-sm text-stone-800 mt-2 font-medium">
                    {request.firstName} {request.lastName}
                  </p>
                  <div className="flex items-center justify-between gap-2">
                    <p className="text-xs text-stone-500">
                      {request.relationshipType === 'SPOUSE'
                        ? t('member_self_service.relation_spouse')
                        : t('member_self_service.relation_child')}
                    </p>
                    {request.status === 'PENDING' && (
                      <button
                        type="button"
                        onClick={() => openFamilyForm(request)}
                        className="text-xs font-medium text-emerald-700 hover:underline"
                      >
                        {t('member_self_service.family_edit')}
                      </button>
                    )}
                  </div>
                  {request.status === 'REJECTED' && request.rejectionReason && (
                    <p className="text-xs text-red-700 mt-2">
                      {t('member_self_service.rejection_reason')}: {request.rejectionReason}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      {mode === 'profile' && (
        <Modal title={t('member_self_service.edit_profile')} onClose={() => setMode(null)}>
          <form onSubmit={submitProfileChange} className="space-y-4">
            <p className="text-sm text-gray-600">{t('member_self_service.edit_profile_hint')}</p>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <Field label={t('member_self_service.field_firstName')} required>
                <input
                  required
                  value={profileForm.firstName}
                  onChange={(e) => setProfileForm({ ...profileForm, firstName: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_lastName')}>
                <input
                  value={profileForm.lastName}
                  onChange={(e) => setProfileForm({ ...profileForm, lastName: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_gender')}>
                <select
                  value={profileForm.gender}
                  onChange={(e) => setProfileForm({ ...profileForm, gender: e.target.value })}
                  className="input"
                >
                  <option value="">—</option>
                  <option value="MALE">{t('member_self_service.gender_male')}</option>
                  <option value="FEMALE">{t('member_self_service.gender_female')}</option>
                  <option value="OTHER">{t('member_self_service.gender_other')}</option>
                </select>
              </Field>
              <Field label={t('member_self_service.field_dateOfBirth')}>
                <DateInput
                  name="dateOfBirth"
                  value={profileForm.dateOfBirth}
                  onChange={(iso) => setProfileForm({ ...profileForm, dateOfBirth: iso })}
                  className="text-sm"
                />
              </Field>
              <Field label={t('member_self_service.field_email')}>
                <input
                  type="email"
                  value={profileForm.email}
                  onChange={(e) => setProfileForm({ ...profileForm, email: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_idNumber')}>
                <input
                  value={profileForm.idNumber}
                  onChange={(e) => setProfileForm({ ...profileForm, idNumber: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_phone')}>
                <PhoneInput
                  international
                  name="phone"
                  value={/^\+\d+$/.test(profileForm.phone) ? profileForm.phone : undefined}
                  onChange={(value) => setProfileForm({ ...profileForm, phone: value ?? '' })}
                  labels={phoneLabels}
                  countrySelectComponent={CountrySelectWithFlags}
                  countrySelectProps={{
                    searchPlaceholder: t('register_member.phone_country_search'),
                    noResultsLabel: t('register_member.phone_country_empty'),
                  }}
                  placeholder={t('register_member.phone_placeholder')}
                  className="phone-field w-full px-3 py-2 border border-stone-300 rounded-lg text-sm focus-within:ring-2 focus-within:ring-emerald-500 focus-within:border-emerald-500"
                />
                {profileForm.phone && !/^\+\d+$/.test(profileForm.phone) && (
                  <span className="mt-1 block text-xs text-amber-700">
                    {t('member_self_service.legacy_phone', { phone: profileForm.phone })}
                  </span>
                )}
              </Field>
              <Field label={t('member_self_service.field_phoneSecondary')}>
                <PhoneInput
                  international
                  name="phoneSecondary"
                  value={/^\+\d+$/.test(profileForm.phoneSecondary) ? profileForm.phoneSecondary : undefined}
                  onChange={(value) => setProfileForm({ ...profileForm, phoneSecondary: value ?? '' })}
                  labels={phoneLabels}
                  countrySelectComponent={CountrySelectWithFlags}
                  countrySelectProps={{
                    searchPlaceholder: t('register_member.phone_country_search'),
                    noResultsLabel: t('register_member.phone_country_empty'),
                  }}
                  placeholder={t('register_member.phone_placeholder')}
                  className="phone-field w-full px-3 py-2 border border-stone-300 rounded-lg text-sm focus-within:ring-2 focus-within:ring-emerald-500 focus-within:border-emerald-500"
                />
                {profileForm.phoneSecondary && !/^\+\d+$/.test(profileForm.phoneSecondary) && (
                  <span className="mt-1 block text-xs text-amber-700">
                    {t('member_self_service.legacy_phone', { phone: profileForm.phoneSecondary })}
                  </span>
                )}
              </Field>
              <Field label={t('member_self_service.field_address')} className="sm:col-span-2">
                <input
                  value={profileForm.address}
                  onChange={(e) => setProfileForm({ ...profileForm, address: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_city')}>
                <input
                  value={profileForm.city}
                  onChange={(e) => setProfileForm({ ...profileForm, city: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_country')}>
                <input
                  value={profileForm.country}
                  onChange={(e) => setProfileForm({ ...profileForm, country: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_postalCode')}>
                <input
                  value={profileForm.postalCode}
                  onChange={(e) => setProfileForm({ ...profileForm, postalCode: e.target.value })}
                  className="input"
                />
              </Field>
            </div>
            <Field label={t('member_self_service.note')}>
              <textarea
                rows={2}
                value={profileForm.memberNote}
                onChange={(e) => setProfileForm({ ...profileForm, memberNote: e.target.value })}
                className="input"
                placeholder={t('member_self_service.note_placeholder')}
              />
            </Field>
            <ModalActions
              submitting={submitting}
              submitLabel={t('member_self_service.submit')}
              cancelLabel={t('common.cancel')}
              onCancel={() => setMode(null)}
            />
          </form>
        </Modal>
      )}

      {mode === 'family' && (
        <Modal
          title={familyEditId ? t('member_self_service.family_edit_title') : t('member_self_service.add_family')}
          onClose={() => setMode(null)}
        >
          <form onSubmit={submitFamilyRequest} className="space-y-4">
            <p className="text-sm text-gray-600">{t('member_self_service.add_family_hint')}</p>
            {pendingFamilyRequests.length > 0 && (
              <Field label={t('member_self_service.family_select_request')}>
                <select
                  value={familyEditId ?? ''}
                  onChange={(e) => {
                    const id = e.target.value ? Number(e.target.value) : null;
                    const existing = id === null ? undefined : pendingFamilyRequests.find((r) => r.id === id);
                    setFamilyEditId(existing ? existing.id : null);
                    setFamilyForm(existing ? familyFormFromRequest(existing) : { ...BLANK_FAMILY_FORM });
                  }}
                  className="input"
                >
                  <option value="">{t('member_self_service.family_new_request')}</option>
                  {pendingFamilyRequests.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.firstName} {r.lastName} — {r.relationshipType === 'SPOUSE'
                        ? t('member_self_service.relation_spouse')
                        : t('member_self_service.relation_child')}
                    </option>
                  ))}
                </select>
              </Field>
            )}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <Field label={t('member_self_service.field_firstName')} required>
                <input
                  required
                  value={familyForm.firstName}
                  onChange={(e) => setFamilyForm({ ...familyForm, firstName: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_lastName')} required>
                <input
                  required
                  value={familyForm.lastName}
                  onChange={(e) => setFamilyForm({ ...familyForm, lastName: e.target.value })}
                  className="input"
                />
              </Field>
              <Field label={t('member_self_service.field_dateOfBirth')} required>
                <DateInput
                  name="dateOfBirth"
                  value={familyForm.dateOfBirth}
                  onChange={(iso) => setFamilyForm({ ...familyForm, dateOfBirth: iso })}
                  required
                  className="text-sm"
                />
              </Field>
              <Field label={t('member_self_service.field_idNumber')}>
                <input
                  value={familyForm.idNumber}
                  onChange={(e) => setFamilyForm({ ...familyForm, idNumber: e.target.value })}
                  className="input"
                  placeholder={t('member_self_service.optional')}
                />
              </Field>
              <Field label={t('member_self_service.field_gender')} required>
                <select
                  required
                  value={familyForm.gender}
                  onChange={(e) => setFamilyForm({ ...familyForm, gender: e.target.value })}
                  className="input"
                >
                  <option value="MALE">{t('member_self_service.gender_male')}</option>
                  <option value="FEMALE">{t('member_self_service.gender_female')}</option>
                  <option value="OTHER">{t('member_self_service.gender_other')}</option>
                </select>
              </Field>
              <Field label={t('member_self_service.relationship')} required>
                <select
                  value={familyForm.relationshipType}
                  onChange={(e) => setFamilyForm({ ...familyForm, relationshipType: e.target.value as 'CHILD' | 'SPOUSE' })}
                  className="input"
                >
                  <option value="CHILD">{t('member_self_service.relation_child')}</option>
                  <option value="SPOUSE">{t('member_self_service.relation_spouse')}</option>
                </select>
              </Field>
              <Field label={t('member_self_service.field_email')} className="sm:col-span-2">
                <input
                  type="email"
                  value={familyForm.email}
                  onChange={(e) => setFamilyForm({ ...familyForm, email: e.target.value })}
                  className="input"
                  placeholder={t('member_self_service.optional')}
                />
              </Field>
              <Field label={t('member_self_service.field_phone')}>
                <PhoneInput
                  international
                  name="familyPhone"
                  value={familyForm.phone || undefined}
                  onChange={(value) => setFamilyForm({ ...familyForm, phone: value ?? '' })}
                  labels={phoneLabels}
                  countrySelectComponent={CountrySelectWithFlags}
                  countrySelectProps={{
                    searchPlaceholder: t('register_member.phone_country_search'),
                    noResultsLabel: t('register_member.phone_country_empty'),
                  }}
                  placeholder={t('register_member.phone_placeholder')}
                  className="phone-field w-full px-3 py-2 border border-stone-300 rounded-lg text-sm focus-within:ring-2 focus-within:ring-emerald-500 focus-within:border-emerald-500"
                />
              </Field>
              <Field label={t('member_self_service.field_phoneSecondary')}>
                <PhoneInput
                  international
                  name="familyPhoneSecondary"
                  value={familyForm.phoneSecondary || undefined}
                  onChange={(value) => setFamilyForm({ ...familyForm, phoneSecondary: value ?? '' })}
                  labels={phoneLabels}
                  countrySelectComponent={CountrySelectWithFlags}
                  countrySelectProps={{
                    searchPlaceholder: t('register_member.phone_country_search'),
                    noResultsLabel: t('register_member.phone_country_empty'),
                  }}
                  placeholder={t('register_member.phone_placeholder')}
                  className="phone-field w-full px-3 py-2 border border-stone-300 rounded-lg text-sm focus-within:ring-2 focus-within:ring-emerald-500 focus-within:border-emerald-500"
                />
              </Field>
            </div>
            <Field label={t('member_self_service.note')}>
              <textarea
                rows={2}
                value={familyForm.memberNote}
                onChange={(e) => setFamilyForm({ ...familyForm, memberNote: e.target.value })}
                className="input"
                placeholder={t('member_self_service.note_placeholder')}
              />
            </Field>
            <ModalActions
              submitting={submitting}
              submitLabel={t('member_self_service.submit')}
              cancelLabel={t('common.cancel')}
              onCancel={() => setMode(null)}
            />
          </form>
        </Modal>
      )}
    </div>
  );
}

function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: React.ReactNode }) {
  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-start justify-center overflow-y-auto p-4">
      <div role="dialog" aria-modal="true" className="bg-white rounded-xl shadow-xl w-full max-w-2xl my-8">
        <div className="flex items-center justify-between border-b border-stone-200 px-5 py-4">
          <h3 className="text-lg font-bold text-stone-900">{title}</h3>
          <button type="button" onClick={onClose} className="text-stone-400 hover:text-stone-700" aria-label="Close">
            <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
            </svg>
          </button>
        </div>
        <div className="px-5 py-4">{children}</div>
      </div>
    </div>
  );
}

function Field({ label, required, className, children }: { label: string; required?: boolean; className?: string; children: React.ReactNode }) {
  return (
    <label className={`block ${className || ''}`}>
      <span className="block text-sm font-medium text-stone-700 mb-1">
        {label}
        {required && <span className="text-red-600"> *</span>}
      </span>
      {children}
    </label>
  );
}

function ModalActions({ submitting, submitLabel, cancelLabel, onCancel }: {
  submitting: boolean;
  submitLabel: string;
  cancelLabel: string;
  onCancel: () => void;
}) {
  return (
    <div className="flex justify-end gap-3 pt-2">
      <button
        type="button"
        onClick={onCancel}
        className="px-4 py-2 text-stone-600 border border-stone-300 rounded-lg hover:bg-stone-50 transition"
      >
        {cancelLabel}
      </button>
      <button
        type="submit"
        disabled={submitting}
        className="px-4 py-2 bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition disabled:opacity-50"
      >
        {submitting ? '...' : submitLabel}
      </button>
    </div>
  );
}
