"use client";
import Link from "next/link";
import { useTranslation } from "react-i18next";
import type { Supporter } from "@/lib/supporters";

/** supporters 가 null 이면 목록을 불러오지 못한 것이고, [] 이면 공개 후원자가 없는 것이다. */
export default function ThanksClient({ supporters }: { supporters: Supporter[] | null }) {
  const { t } = useTranslation();
  return (
    <main className="krds-page krds-page--narrow">
      <div className="krds-page-head">
        <div>
          <p className="krds-breadcrumb">
            <Link href="/">{t("thanks.breadcrumbHome")}</Link>
            <span aria-hidden="true"> › </span>
            {t("thanks.title")}
          </p>
          <h1 className="krds-title">{t("thanks.title")}</h1>
          <p className="krds-desc">{t("thanks.description")}</p>
        </div>
      </div>

      {supporters?.length ? (
        <ul className="krds-card">
          {supporters.map(({ name, date }, i) => (
            <li
              key={i}
              className="flex items-baseline justify-between gap-4 border-b border-[var(--krds-gray-10)] px-5 py-[14px] last:border-b-0"
            >
              <span className={`min-w-0 break-words ${name ? "font-bold text-[var(--krds-gray-90)]" : "text-[var(--krds-gray-60)]"}`}>
                {name ?? t("thanks.anonymous")}
              </span>
              {date && (
                <time dateTime={date} className="shrink-0 text-[15px] tabular-nums text-[var(--krds-gray-50)]">
                  {date}
                </time>
              )}
            </li>
          ))}
        </ul>
      ) : (
        <p className="krds-card krds-empty">{t(supporters ? "thanks.empty" : "thanks.unavailable")}</p>
      )}
    </main>
  );
}
