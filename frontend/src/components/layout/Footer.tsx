// frontend/src/components/Footer.tsx
"use client";
import Link from "next/link";
import { useTranslation } from "react-i18next";
import DonationButton from "./DonationButton";

export default function Footer() {
  const { t } = useTranslation();
  return (
    // 저작권 문구와 후원 묶음(감사 페이지 링크 + 후원 버튼)을 한 줄에 두고, 한 줄에 다 들어가지 않으면 묶음이 다음 줄로 내려간다. 묶음은 어느 경우든 오른쪽 끝에 붙는다
    <footer className="flex flex-wrap items-center justify-center gap-x-3 gap-y-2 bg-[var(--surface)] border-t border-[var(--line)] px-4 py-5 text-center text-[13px] leading-relaxed text-[var(--text-muted)]">
      <p className="grow">
        {t("footer")}
        {" | GitHub: "}
        <a
          href="https://github.com/lshlsh3690/disaster-alert-archive"
          target="_blank"
          rel="noopener noreferrer"
          className="break-all underline underline-offset-2 hover:text-[var(--text-body)]"
        >
          github.com/lshlsh3690/disaster-alert-archive
        </a>
      </p>
      <div className="ml-auto flex flex-wrap items-center justify-end gap-x-3 gap-y-2">
        {/* 모든 페이지에 있는 링크라 미리 불러오지 않는다 */}
        <Link href="/thanks" prefetch={false} className="py-1 underline underline-offset-2 hover:text-[var(--text-body)]">
          {t("thanks.title")}
        </Link>
        <DonationButton />
      </div>
    </footer>
  );
}
