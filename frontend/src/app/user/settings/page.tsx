// frontend/src/app/user/settings/page.tsx
"use client";

import { useEffect, useRef } from "react";
import { useRouter } from "next/navigation";
import { useAuthStore } from "@/store/authStore";
import NotificationSettings from "@/components/notification/NotificationSettings";
import { useTranslation } from "react-i18next";
import { clearDeviceSession } from "@/lib/session";
import DeleteAccount from "./DeleteAccount";

export default function AccountSettingsPage() {
  const { t } = useTranslation();
  const router = useRouter();
  const user = useAuthStore((s) => s.user);
  const isInitializing = useAuthStore((s) => s.isInitializing);
  // 탈퇴 직후 로그인 정보를 지우면 아래 가드가 /login 으로 보내므로, 홈으로 가는 중임을 표시한다
  const withdrawnRef = useRef(false);

  useEffect(() => {
    if (!isInitializing && !user && !withdrawnRef.current) router.push("/login");
  }, [user, isInitializing, router]);

  const handleWithdrawn = () => {
    withdrawnRef.current = true;
    clearDeviceSession();
    router.replace("/");
  };

  if (isInitializing || !user) return null;

  return (
    <main className="bg-[var(--canvas)] min-h-[calc(100vh-48px)]">
      <div className="mx-auto max-w-3xl px-4 py-8 space-y-5">
        <header>
          <h1 className="text-2xl font-bold text-[var(--ink)] tracking-tight">{t("userSettings.title")}</h1>
          <p className="mt-1 text-[13px] text-[var(--text-muted)]">{t("userSettings.description")}</p>
        </header>

        {/* 프로필 정보 */}
        <section className="space-y-3 rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-6 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
          <h2 className="text-lg font-semibold text-[var(--ink)]">{t("userSettings.profileInfo")}</h2>
          <InfoRow label={t("userSettings.email")} value={user.email ?? "-"} />
          <InfoRow label={t("userSettings.nickname")} value={user.nickname ?? "-"} />
        </section>

        {/* 알림 설정 */}
        <section className="rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-6 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
          <NotificationSettings />
        </section>

        {/* 계정 관리 */}
        <section className="space-y-3 rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-6 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
          <h2 className="text-lg font-semibold text-[var(--ink)]">{t("userSettings.accountManagement")}</h2>
          <button
            type="button"
            className="w-full rounded-[var(--radius-card)] border border-[var(--line)] px-4 py-3 text-left transition-colors hover:bg-[var(--blue-soft)] hover:border-[var(--blue)] focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--blue-soft)]"
            onClick={() => alert(t("userSettings.changePasswordComingSoon"))}
          >
            <div className="font-medium text-[var(--ink)]">{t("userSettings.changePassword")}</div>
            <div className="mt-1 text-xs text-[var(--text-muted)]">{t("userSettings.changePasswordDesc")}</div>
          </button>
          {user.memberId !== null && <DeleteAccount memberId={user.memberId} onWithdrawn={handleWithdrawn} />}
        </section>
      </div>
    </main>
  );
}

function InfoRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-center justify-between gap-4 border-b border-[var(--line)] py-2 last:border-0">
      <span className="text-[13px] text-[var(--text-muted)]">{label}</span>
      <span className="min-w-0 truncate text-[13px] font-medium text-[var(--text-body)]">{value}</span>
    </div>
  );
}
