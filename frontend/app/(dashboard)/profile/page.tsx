'use client';

import { useEffect, useState, useRef } from 'react';
import FamilyTree from '@/components/family-tree';
import GenealogyTree from '@/components/GenealogyTree';
import ComprehensiveFamilyTree from '@/components/comprehensive-family-tree';
import MemberSelfService from '@/components/MemberSelfService';
import { relationshipApi, memberApi, profileImageApi } from '@/lib/api';
import { useTranslation } from '@/lib/i18n/LanguageContext';
import { useAuth } from '@/lib/auth/AuthContext';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/Card';
import { portalApi } from '@/lib/api';
import { Member } from '@/types';
import { getStatusColor, getLocalizedStatus } from '@/lib/utils';
import { useDateFormat } from '@/lib/DateFormatContext';

export default function ProfilePage() {
  const { user, loading: authLoading } = useAuth();
  const [profile, setProfile] = useState<Member | null>(null);
  const { formatDate } = useDateFormat();
  const [loading, setLoading] = useState(true);
  const [partner, setPartner] = useState<Member | null>(null);
  const [father, setFather] = useState<Member | null>(null);
  const [mother, setMother] = useState<Member | null>(null);
  const [siblings, setSiblings] = useState<Member[]>([]);
  const [children, setChildren] = useState<Member[]>([]);
  const [familyTreeTab, setFamilyTreeTab] = useState<'immediate' | 'genealogy'>('immediate');
  const [genealogyData, setGenealogyData] = useState<any>(null);
  const [genealogyLoading, setGenealogyLoading] = useState(false);
  const [profileImageUrl, setProfileImageUrl] = useState<string | null>(null);
  const [uploadingImage, setUploadingImage] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);
  // Fetch genealogy data when genealogy tab is selected
  useEffect(() => {
    const fetchGenealogyGraph = async () => {
      if (!profile?.personId) return;
      try {
        setGenealogyLoading(true);
        const response = await fetch(`/api/genealogy/persons/${profile.personId}/graph`);
        if (!response.ok) throw new Error('Failed to load genealogy graph');
        const graphData = await response.json();
        setGenealogyData(graphData);
      } catch (err) {
        setGenealogyData(null);
      } finally {
        setGenealogyLoading(false);
      }
    };
    if (familyTreeTab === 'genealogy' && !genealogyData && profile?.personId) {
      fetchGenealogyGraph();
    }
  }, [familyTreeTab, profile?.personId]);

    const { t } = useTranslation();

  useEffect(() => {
    // Wait until AuthContext has hydrated the session from /api/me. Sign-in usually
    // happens on auth.<domain>, a different origin, so localStorage on this tenant
    // subdomain may be empty even for a linked member — use the session's personId.
    if (authLoading) return;
    const fetchData = async () => {
      const personId = user?.personId ?? localStorage.getItem('personId');
      const memberId = localStorage.getItem('memberId');
      if (!personId && !memberId) {
        setLoading(false);
        return;
      }
      try {
        const profileData: any = await portalApi.getProfile();
        setProfile(profileData);

        // Set profile image URL if available
        if (profileData.profileImageUrl) {
          setProfileImageUrl(profileData.profileImageUrl + '?t=' + Date.now());
        }

        // Fetch family relationships if personId is available
        if (profileData.personId) {
          try {
            const relationships = await relationshipApi.getRelationships(profileData.personId);
            // Fetch all persons for mapping
            // Note: /persons API returns PersonDTO with 'id' (Long) but no 'personId' field.
            // We normalize so that personId is always set as a string for consistent matching.
            const rawMembers: any[] = await memberApi.getAll() as any[];
            const allMembers: Member[] = rawMembers.map((m: any) => ({
              ...m,
              id: String(m.id),
              personId: String(m.personId || m.id),
            }));

            // Partner
            const spouseRel = relationships.find((r: any) => r.relationshipType === 'SPOUSE');
            if (spouseRel) {
              const spouse = allMembers.find((m) => m.personId === String(spouseRel.relatedPersonId));
              if (spouse) setPartner(spouse);
            }
            // Father
            const fatherRel = relationships.find((r: any) => r.relationshipType === 'FATHER');
            if (fatherRel) {
              const fatherMember = allMembers.find((m) => m.personId === String(fatherRel.relatedPersonId));
              if (fatherMember) setFather(fatherMember);
            }
            // Mother
            const motherRel = relationships.find((r: any) => r.relationshipType === 'MOTHER');
            if (motherRel) {
              const motherMember = allMembers.find((m) => m.personId === String(motherRel.relatedPersonId));
              if (motherMember) setMother(motherMember);
            }
            // Children
            const childRels = relationships.filter((r: any) => r.relationshipType === 'CHILD');
            if (childRels.length > 0) {
              const childMembers = childRels
                .map((rel: any) => allMembers.find((m) => m.personId === String(rel.relatedPersonId)))
                .filter(Boolean);
              setChildren(childMembers as Member[]);
            }
            // Siblings (not direct in GEDCOM, but can be inferred if needed)
            // Optionally, fetch siblings if required
          } catch (err) {
            // No relationships found
          }
        }
      } catch (error) {
        console.error('Failed to fetch profile data:', error);
      } finally {
        setLoading(false);
      }
    };

    fetchData();
  }, [authLoading, user?.personId]);

  const handleProfileImageUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploadingImage(true);
    try {
      const result = await profileImageApi.uploadMy(file);
      setProfileImageUrl(result.imageUrl + '?t=' + Date.now());
    } catch {
      // silently fail for profile page
    } finally {
      setUploadingImage(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const handleProfileImageDelete = async () => {
    try {
      await profileImageApi.deleteMy();
      setProfileImageUrl(null);
    } catch {
      // silently fail
    }
  };

  if (loading) {
    return (
      <div className="p-4 md:p-8">
        <div className="animate-pulse space-y-4">
          <div className="h-8 bg-gray-200 rounded w-1/4"></div>
          <div className="h-64 bg-gray-200 rounded-xl"></div>
        </div>
      </div>
    );
  }

  if (!profile) {
    return (
      <div className="p-4 md:p-8">
        <Card>
          <CardContent className="p-12 text-center">
            <svg className="w-16 h-16 mx-auto text-gray-400 mb-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z" />
            </svg>
            <h3 className="text-xl font-semibold text-gray-900 mb-2">{t('profile.no_profile_title') || 'No Member Profile'}</h3>
            <p className="text-gray-600">{t('profile.no_profile_message') || 'Your account is not linked to a member profile. Please contact an administrator.'}</p>
          </CardContent>
        </Card>
      </div>
    );
  }

  return (
    <div className="p-4 md:p-8">
      <div className="mb-8">
        <h1 className="text-2xl md:text-3xl font-bold text-charcoal mb-2">{t('sidebar.my_profile')}</h1>
        <p className="text-gray-600">{t('member_detail.view_membership_details')}</p>
      </div>

      {/* Profile Header with Image */}
      <div className="mb-6 md:mb-8">
        <div className="bg-white rounded-lg shadow-lg p-4 md:p-6 flex items-center gap-6">
          <div className="relative group">
            <div className="w-24 h-24 rounded-full overflow-hidden bg-emerald-100 flex items-center justify-center border-2 border-emerald-200">
              {profileImageUrl ? (
                <img
                  src={profileImageUrl}
                  alt="Profile"
                  className="w-full h-full object-cover"
                />
              ) : (
                <span className="text-3xl font-bold text-emerald-700">
                  {`${profile.firstName?.[0] || ''}${profile.lastName?.[0] || ''}`.toUpperCase()}
                </span>
              )}
            </div>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              disabled={uploadingImage}
              className="absolute inset-0 rounded-full bg-black/40 opacity-0 group-hover:opacity-100 transition flex items-center justify-center"
              title={t('account.upload_photo')}
            >
              <svg xmlns="http://www.w3.org/2000/svg" className="h-8 w-8 text-white" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M3 9a2 2 0 012-2h.93a2 2 0 001.664-.89l.812-1.22A2 2 0 0110.07 4h3.86a2 2 0 011.664.89l.812 1.22A2 2 0 0018.07 7H19a2 2 0 012 2v9a2 2 0 01-2 2H5a2 2 0 01-2-2V9z" />
                <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 13a3 3 0 11-6 0 3 3 0 016 0z" />
              </svg>
            </button>
          </div>
          <div className="flex-1">
            <h2 className="text-xl font-semibold text-charcoal">{profile.firstName} {profile.lastName}</h2>
            <p className="text-sm text-gray-500 mb-3">{t('account.profile_photo_hint')}</p>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => fileInputRef.current?.click()}
                disabled={uploadingImage}
                className="px-4 py-2 text-sm bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition disabled:opacity-50"
              >
                {uploadingImage ? t('account.uploading') : t('account.upload_photo')}
              </button>
              {profileImageUrl && (
                <button
                  type="button"
                  onClick={handleProfileImageDelete}
                  className="px-4 py-2 text-sm bg-red-50 text-red-700 rounded-lg hover:bg-red-100 transition"
                >
                  {t('account.remove_photo')}
                </button>
              )}
            </div>
          </div>
          <input
            ref={fileInputRef}
            type="file"
            accept="image/jpeg,image/png,image/webp,image/gif"
            className="hidden"
            onChange={handleProfileImageUpload}
          />
        </div>
      </div>

      {/* Profile Information */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 md:gap-6 mb-6 md:mb-8">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>{t('member_detail.personal_information')}</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div>
                <p className="text-sm text-gray-600 mb-1">{t('member_detail.full_name')}</p>
                <p className="font-medium text-charcoal">
                  {profile.firstName} {profile.lastName}
                </p>
              </div>
              <div>
                <p className="text-sm text-gray-600 mb-1">{t('member_detail.email')}</p>
                <p className="font-medium text-charcoal">{profile.email ? profile.email : ''}</p>
              </div>
              <div>
                <p className="text-sm text-gray-600 mb-1">{t('member_detail.phone')}</p>
                <p className="font-medium text-charcoal">{profile.phone ? profile.phone : ''}</p>
              </div>
              <div>
                <p className="text-sm text-gray-600 mb-1">{t('member_detail.member_since')}</p>
                <p className="font-medium text-charcoal">{formatDate(profile.memberSince)}</p>
              </div>
              <div>
                <p className="text-sm text-gray-600 mb-1">{t('common.status')}</p>
                <div className="flex items-center space-x-2">
                  <span
                    className={`inline-block px-2 py-1 text-xs font-medium rounded-full ${getStatusColor(
                      profile.status || profile.membershipStatus || 'ACTIVE'
                    )}`}
                  >
                    {t(getLocalizedStatus(profile.status || profile.membershipStatus || 'ACTIVE'))}
                  </span>
                  {profile.status === 'DECEASED' && (
                    <svg className="w-4 h-4 text-red-600" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-2.5L13.732 4c-.77-.833-1.964-.833-2.732 0L3.732 16.5c-.77.833.192 2.5 1.732 2.5z" />
                    </svg>
                  )}
                </div>
              </div>
              {/* Show date of death if the member is deceased */}
              {profile.dateOfDeath && (
                <div className="md:col-span-2 bg-red-50 border border-red-200 rounded-lg p-4">
                  <div className="flex items-center">
                    <svg className="w-5 h-5 text-red-600 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-2.5L13.732 4c-.77-.833-1.964-.833-2.732 0L3.732 16.5c-.77.833.192 2.5 1.732 2.5z" />
                    </svg>
                    <p className="text-sm text-red-800 font-medium">
                      {t('member_detail.date_of_death')}
                    </p>
                  </div>
                  <p className="text-red-900 font-medium">{formatDate(profile.dateOfDeath)}</p>
                </div>
              )}
              {profile.partnerName && (
                <div>
                  <p className="text-sm text-gray-600 mb-1">{t('member_detail.partner')}</p>
                  <p className="font-medium text-charcoal">{profile.partnerName}</p>
                </div>
              )}
            </div>
          </CardContent>
        </Card>
      </div>

      {/* Member self-service: request a profile change or add a family member */}
      <MemberSelfService profile={profile} />

      {/* Family Tree Tabs */}
      {profile && (
        <div className="mb-8">
          <h2 className="text-xl font-semibold text-gray-900 mb-4">{t('member_detail.family_tree')}</h2>
          <div className="flex gap-2 mb-4 border-b border-stone-200">
            <button
              onClick={() => setFamilyTreeTab('immediate')}
              className={`px-4 py-2 font-medium transition-colors ${
                familyTreeTab === 'immediate'
                  ? 'text-emerald-700 border-b-2 border-emerald-700'
                  : 'text-stone-600 hover:text-stone-900'
              }`}
            >
              {t('member_detail.immediate_family')}
            </button>
            <button
              onClick={() => setFamilyTreeTab('genealogy')}
              className={`px-4 py-2 font-medium transition-colors ${
                familyTreeTab === 'genealogy'
                  ? 'text-emerald-700 border-b-2 border-emerald-700'
                  : 'text-stone-600 hover:text-stone-900'
              }`}
            >
              {t('member_detail.full_genealogy')}
            </button>
          </div>
          {familyTreeTab === 'immediate' && (
            <FamilyTree
              member={profile}
              partner={partner || undefined}
              father={father || undefined}
              mother={mother || undefined}
              siblings={siblings}
              children={children}
            />
          )}
          {familyTreeTab === 'genealogy' && (
            <div>
              {genealogyLoading ? (
                <div className="bg-stone-50 rounded-lg border border-stone-200 p-6 md:p-12 text-center">
                  <div className="animate-pulse">
                    <div className="h-[400px] md:h-[600px] bg-gray-200 rounded"></div>
                  </div>
                  <p className="text-stone-600 mt-4">{t('member_detail.loading_genealogy')}</p>
                </div>
              ) : genealogyData && genealogyData.nodes?.length > 0 ? (
                <div className="h-[400px] md:h-[600px] bg-white rounded-lg border border-stone-200">
                  <GenealogyTree 
                    data={genealogyData}
                    onNodeClick={(nodeId: string, nodeType: string) => {
                      if (nodeType === 'PERSON') {
                        // Optionally, navigate to a detail page
                      }
                    }}
                  />
                </div>
              ) : (
                <div className="bg-stone-50 rounded-lg border border-stone-200 p-6 md:p-12 text-center text-stone-600">
                  <p className="text-lg mb-2">{t('member_detail.no_genealogy_data')}</p>
                  <p className="text-sm">{t('member_detail.add_family_relationships')}</p>
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
