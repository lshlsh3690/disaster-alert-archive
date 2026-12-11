"use client";

import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import Button from "@/components/ui/Button";
import { withdrawMember } from "@/api/memberApi";

const NOTICE_KEYS = [
  "userSettings.deleteAccountNoticeAccount",
  "userSettings.deleteAccountNoticeAlerts",
  "userSettings.deleteAccountNoticePosts",
  "userSettings.deleteAccountNoticeRejoin",
] as const;

/**
 * 회원 탈퇴 버튼. 누르면 아래에 되돌릴 수 없다는 안내가 펼쳐지고, 확인란을 체크해야 탈퇴 버튼이 켜진다.
 * 탈퇴가 끝나면 onWithdrawn 을 부른다(이 기기의 로그인 상태 정리와 이동은 부른 쪽이 한다).
 */
export default function DeleteAccount({ memberId, onWithdrawn }: { memberId: number; onWithdrawn: () => void }) {
  const { t } = useTranslation();
  const [confirming, setConfirming] = useState(false);
  const [acknowledged, setAcknowledged] = useState(false);
  const withdraw = useMutation({ mutationFn: () => withdrawMember(memberId), onSuccess: onWithdrawn });

  const close = () => {
    setConfirming(false);
    setAcknowledged(false);
    withdraw.reset();
  };

  return (
    <div className="space-y-3">
      <button
        type="button"
        aria-expanded={confirming}
        aria-controls="delete-account-confirm"
        disabled={withdraw.isPending}
        className="w-full rounded-[var(--radius-card)] border border-[#f3c7c1] px-4 py-3 text-left transition-colors hover:bg-[var(--coral-soft)] focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--coral-soft)]"
        onClick={() => (confirming ? close() : setConfirming(true))}
      >
        <div className="font-medium text-[var(--coral)]">{t("userSettings.deleteAccount")}</div>
        <div className="mt-1 text-xs text-[var(--text-muted)]">{t("userSettings.deleteAccountDesc")}</div>
      </button>

      {confirming && (
        <div
          id="delete-account-confirm"
          role="group"
          aria-labelledby="delete-account-confirm-title"
          className="space-y-4 rounded-[var(--radius-card)] border border-[#f3c7c1] bg-[var(--coral-soft)] p-4"
        >
          <h3 id="delete-account-confirm-title" className="font-semibold text-[var(--coral)]">
            {t("userSettings.deleteAccountConfirmTitle")}
          </h3>
          <ul className="list-disc space-y-1 pl-5 text-[13px] text-[var(--text-body)]">
            {NOTICE_KEYS.map((key) => (
              <li key={key}>{t(key)}</li>
            ))}
          </ul>
          <label className="flex items-start gap-2 text-[13px] font-medium text-[var(--ink)]">
            <input
              type="checkbox"
              autoFocus
              checked={acknowledged}
              disabled={withdraw.isPending}
              onChange={(e) => setAcknowledged(e.target.checked)}
              className="mt-0.5 h-4 w-4 shrink-0 accent-[var(--coral)]"
            />
            {t("userSettings.deleteAccountAcknowledge")}
          </label>
          {withdraw.isError && (
            <p role="alert" className="text-[13px] text-[var(--coral)]">
              {t("userSettings.deleteAccountFailed")}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={close} disabled={withdraw.isPending}>
              {t("userSettings.deleteAccountCancel")}
            </Button>
            <Button
              variant="danger"
              onClick={() => withdraw.mutate()}
              disabled={!acknowledged}
              isLoading={withdraw.isPending}
            >
              {t("userSettings.deleteAccountConfirm")}
            </Button>
          </div>
        </div>
      )}
    </div>
  );
}
