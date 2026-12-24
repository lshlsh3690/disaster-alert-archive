// frontend/src/components/Footer.tsx
"use client";
import { useTranslation } from "react-i18next";
import DonationButton from "./DonationButton";

export default function Footer() {
  const { t } = useTranslation();
  return (
    // 저작권 문구와 후원 버튼을 한 줄에 두고, 한 줄에 다 들어가지 않으면 버튼이 다음 줄로 내려간다. 버튼은 어느 경우든 오른쪽 끝에 붙는다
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
      <DonationButton />
    </footer>
  );
}
