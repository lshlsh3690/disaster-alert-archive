// frontend/src/components/layout/DonationButton.tsx
"use client";
import { useTranslation } from "react-i18next";

// 빌드 시점에 번들에 들어간다. 값이 없으면 버튼을 그리지 않는다.
const DONATION_URL = process.env.NEXT_PUBLIC_BUYMEACOFFEE_URL?.trim();

/**
 * Buy Me a Coffee 후원 링크. NEXT_PUBLIC_BUYMEACOFFEE_URL 이 비어 있으면 아무것도 그리지 않는다.
 * 후원 대가(혜택)는 두지 않는다. 공개 후원자 목록은 /thanks 에 있다.
 */
export default function DonationButton() {
  const { t } = useTranslation();
  if (!DONATION_URL) return null;
  return (
    <a
      href={DONATION_URL}
      target="_blank"
      rel="noopener noreferrer"
      className="ml-auto inline-block max-w-full rounded-[var(--radius-control)] border border-[var(--line)] px-3 py-1 font-medium text-[var(--text-body)] hover:bg-[var(--blue-soft)] hover:text-[var(--blue)]"
    >
      {t("donation")}
    </a>
  );
}
