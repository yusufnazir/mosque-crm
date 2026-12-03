'use client';

import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import Link from 'next/link';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/Card';
import { memberApi } from '@/lib/api';
import { isPlanRestriction } from '@/lib/api';
import { familyApi } from '@/lib/familyApi';
import { useTranslation } from '@/lib/i18n/LanguageContext';
import { useAuth } from '@/lib/auth/AuthContext';
import { useSubscription } from '@/lib/subscription/SubscriptionContext';
import RecentCommunicationsCard from '@/components/RecentCommunicationsCard';
import DashboardCharts from '@/components/DashboardCharts';

export default function DashboardPage() {
  const { t } = useTranslation();
  const { can, user } = useAuth();
  const { hasFeature } = useSubscription();
  const [stats, setStats] = useState({
    totalFamilies: 0,
    activeMembers: 0,
  });
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    fetchDashboardStats();
  }, []);

  const fetchDashboardStats = async () => {
    try {
      setLoading(true);
      // Fetch families data
      const familiesData: any = await familyApi.getAll();
      const totalFamilies = !isPlanRestriction(familiesData) && typeof familiesData.count === 'number' ? familiesData.count : 0;
      // Fetch members count (lightweight - no full entity loading)
      const memberStats: any = await memberApi.getStats();
      const activeMembers = !isPlanRestriction(memberStats) && memberStats.active ? memberStats.active : 0;
      setStats({ totalFamilies, activeMembers });
    } catch (error) {
      console.error('Failed to fetch dashboard stats:', error);
    } finally {
      setLoading(false);
    }
  };

  if (loading) {
    return (
      <div className="p-4 md:p-8">
        <div className="animate-pulse space-y-4">
          <div className="h-8 bg-gray-200 rounded w-1/4"></div>
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-6">
            {[1, 2].map((i) => (
              <div key={i} className="h-32 bg-gray-200 rounded-xl"></div>
            ))}
          </div>
        </div>
      </div>
    );
  }

  const statCards = [
    {
      title: t('dashboard.total_families'),
      value: stats.totalFamilies,
      bgColor: 'bg-emerald-50',
      iconColor: 'text-emerald-700',
      icon: (
        <svg className="w-8 h-8" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M12 4a8 8 0 018 8 8 8 0 11-16 0 8 8 0 018-8zm0 4a4 4 0 100 8 4 4 0 000-8z" />
        </svg>
      ),
    },
    {
      title: t('dashboard.active_members'),
      value: stats.activeMembers,
      bgColor: 'bg-emerald-50',
      iconColor: 'text-emerald-600',
      icon: (
        <svg className="w-8 h-8" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      ),
    },
  ];

  // Shortcuts for members: visible only for accounts linked to a member profile.
  const shortcuts: { href: string; label: string; className: string; icon: ReactNode }[] = [];
  if (can('profile.view') && hasFeature('member.portal')) {
    shortcuts.push({
      href: '/profile',
      label: t('dashboard.my_profile'),
      className: 'bg-primary-600 hover:bg-primary-700',
      icon: (
        <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z" />
        </svg>
      ),
    });
  }
  if (can('business_directory.register_own') && hasFeature('business.directory')) {
    shortcuts.push({
      href: '/my-businesses',
      label: t('dashboard.my_businesses'),
      className: 'bg-amber-500 hover:bg-amber-600',
      icon: (
        <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M21 13.255A23.931 23.931 0 0112 15c-3.183 0-6.22-.62-9-1.745M16 6V4a2 2 0 00-2-2h-4a2 2 0 00-2 2v2m4 6h.01M5 20h14a2 2 0 002-2V8a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z" />
        </svg>
      ),
    });
  }
  if (can('contribution.view')) {
    shortcuts.push({
      href: '/contributions/types',
      label: t('dashboard.my_contributions'),
      className: 'bg-sky-600 hover:bg-sky-700',
      icon: (
        <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      ),
    });
  }

  return (
    <div className="p-4 md:p-8">
      <div className="mb-8">
        <h1 className="text-2xl md:text-3xl font-bold text-charcoal mb-2">{t('dashboard.title')}</h1>
        <p className="text-gray-600">{t('dashboard.subtitle')}</p>
      </div>

      <div className="grid grid-cols-2 gap-3 md:gap-6">
        {statCards.map((stat) => (
          <Card key={stat.title}>
            <CardContent className="flex items-center justify-between p-4 md:p-6">
              <div className="min-w-0">
                <p className="text-xs md:text-sm text-gray-600 mb-1 truncate">{stat.title}</p>
                <p className="text-2xl md:text-3xl font-bold text-charcoal">{stat.value}</p>
              </div>
              <div className={`${stat.bgColor} ${stat.iconColor} w-10 h-10 md:w-14 md:h-14 rounded-lg flex items-center justify-center flex-shrink-0`}>
                {stat.icon}
              </div>
            </CardContent>
          </Card>
        ))}
      </div>

      {/* Member shortcuts */}
      {user?.personId && shortcuts.length > 0 && (
        <div className="mt-6">
          <h2 className="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">{t('dashboard.my_shortcuts')}</h2>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3 md:gap-4">
            {shortcuts.map((shortcut) => (
              <Link
                key={shortcut.href}
                href={shortcut.href}
                className={`flex items-center gap-3 rounded-xl px-5 py-4 text-white shadow-sm transition-colors ${shortcut.className}`}
              >
                <span className="flex h-10 w-10 flex-shrink-0 items-center justify-center rounded-lg bg-white/20">
                  {shortcut.icon}
                </span>
                <span className="text-sm font-semibold">{shortcut.label}</span>
              </Link>
            ))}
          </div>
        </div>
      )}

      {/* Quick Actions - surfaced above charts for daily use */}
      {(can('member.create') || can('member.view')) && (
        <div className="mt-6">
          <h2 className="text-sm font-semibold text-gray-500 uppercase tracking-wide mb-3">{t('dashboard.quick_actions')}</h2>
          <div className="flex flex-wrap gap-3">
            {can('member.create') && (
              <a
                href="/members/add"
                className="inline-flex items-center gap-2 px-5 py-2.5 bg-emerald-700 text-white rounded-lg hover:bg-emerald-800 transition-colors font-medium text-sm"
              >
                <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M18 9v3m0 0v3m0-3h3m-3 0h-3m-2-5a4 4 0 11-8 0 4 4 0 018 0zM3 20a6 6 0 0112 0v1H3v-1z" />
                </svg>
                {t('dashboard.add_new_member')}
              </a>
            )}
            {can('member.view') && (
              <a
                href="/members"
                className="inline-flex items-center gap-2 px-5 py-2.5 border-2 border-emerald-700 text-emerald-700 rounded-lg hover:bg-emerald-50 transition-colors font-medium text-sm"
              >
                <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0zm6 3a2 2 0 11-4 0 2 2 0 014 0zM7 10a2 2 0 11-4 0 2 2 0 014 0z" />
                </svg>
                {t('members.title')}
              </a>
            )}
          </div>
        </div>
      )}

      {/* Dashboard Charts */}
      <DashboardCharts />

      {/* Recent Communications Card — only visible when feature is enabled and user has permission */}
      {hasFeature('communication.tools') && can('communication.view') && (
        <div className="mt-6">
          <RecentCommunicationsCard />
        </div>
      )}
    </div>
  );
}
