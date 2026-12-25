"use client";

import { useId } from "react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";
import { useEventNews } from "@/lib/queries/useEventNews";
import type { EventNewsArticle } from "@/types/news";

/** 응답의 source 값 → 출처 표기 문구 키. 표에 없는 출처는 표기를 생략한다. */
const SOURCE_LABEL_KEYS: Record<string, string> = {
  YONHAP: "news.sourceYonhap",
};

/** "2026-08-09T21:40:00"(오프셋 없는 KST) → "26/08/09 21:40". 타임라인과 같은 모양이고, 브라우저 시간대로 바꾸지 않는다. */
function formatPublishedAt(value: string) {
  return `${value.slice(2, 4)}/${value.slice(5, 7)}/${value.slice(8, 10)} ${value.slice(11, 16)}`;
}

/**
 * 사건 상세의 관련 기사 칸. 자동 검색 결과라 순위 번호 없이 보이고, 출처와 안내 문구를 함께 단다(FR-006).
 * 칸을 둘지(HIDDEN 이면 두지 않음)와 놓을 자리는 EventDetailClient 가 정한다.
 */
export default function EventNewsSection({ sn, className = "" }: { sn: number; className?: string }) {
  const { t } = useTranslation();
  const titleId = useId();
  const { data, isLoading, isError } = useEventNews(sn);

  const sourceKey = data?.source ? SOURCE_LABEL_KEYS[data.source] : undefined;
  const sourceLine = sourceKey && <p className="text-xs text-[var(--text-muted)]">{t(sourceKey)}</p>;

  const searchButton = data?.searchUrl && (
    <a
      href={data.searchUrl}
      target="_blank"
      rel="noopener noreferrer"
      className="block rounded-[var(--radius-panel-card)] border border-[var(--line)] px-3 py-2 text-center text-sm font-medium text-[var(--text-body)] hover:border-[var(--blue)] hover:text-[var(--blue)]"
    >
      {t("news.searchButton")}
      <span className="sr-only"> ({t("news.opensNewTab")})</span>
    </a>
  );

  let body;
  if (isLoading) {
    body = <p className="text-sm text-[var(--text-muted)]">{t("news.loading")}</p>;
  } else if (isError || !data || data.status === "UNAVAILABLE") {
    body = (
      <>
        <p className="text-sm text-[var(--text-muted)]">{t("news.unavailable")}</p>
        {searchButton}
      </>
    );
  } else if (data.status === "NONE") {
    body = (
      <>
        <p className="text-sm text-[var(--text-muted)]">{t("news.empty")}</p>
        {searchButton}
        {sourceLine}
      </>
    );
  } else {
    body = (
      <>
        <ul>
          {data.articles.map((article) => (
            <ArticleItem key={article.url} article={article} t={t} />
          ))}
        </ul>
        <div className="space-y-0.5 border-t border-[var(--line-soft)] pt-3">
          <p className="text-xs text-[var(--text-muted)]">{t("news.disclaimer")}</p>
          {sourceLine}
        </div>
      </>
    );
  }

  return (
    <aside
      aria-labelledby={titleId}
      aria-busy={isLoading}
      className={`space-y-3 break-keep break-words rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-4 shadow-[0_10px_30px_rgba(28,39,60,0.04)] ${className}`}
    >
      <h2 id={titleId} className="font-semibold text-[var(--ink)]">{t("news.title")}</h2>
      {body}
    </aside>
  );
}

/** 한 줄 = [썸네일] + 글 칸. 사진이 없는 기사는 글 칸만 둔다. */
function ArticleItem({ article, t }: { article: EventNewsArticle; t: TFunction }) {
  return (
    <li className="flex gap-3 border-t border-[var(--line-soft)] py-2.5">
      {article.imageUrl && (
        // 제목 링크와 같은 곳으로 가는 중복 링크라 키보드·화면 낭독기에서는 건너뛴다
        <a href={article.url} target="_blank" rel="noopener noreferrer" tabIndex={-1} aria-hidden="true" className="shrink-0">
          {/* next/image 는 사진을 우리 서버에 복사해 두므로 쓰지 않는다 */}
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            src={article.imageUrl}
            alt=""
            loading="lazy"
            referrerPolicy="no-referrer"
            className="h-14 w-20 rounded-md object-cover"
          />
        </a>
      )}
      <div className="min-w-0 flex-1">
        <a
          href={article.url}
          target="_blank"
          rel="noopener noreferrer"
          className="group inline text-sm font-medium leading-relaxed text-[var(--text-body)] hover:text-[var(--blue)] hover:underline"
        >
          {article.title}
          <svg
            className="ml-1 inline-block align-[-2px] text-[var(--text-subtle)] group-hover:text-[var(--blue)]"
            width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"
          >
            <path d="M14 4h6v6" />
            <path d="M20 4 10 14" />
            <path d="M19 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1h5" />
          </svg>
          <span className="sr-only"> ({t("news.opensNewTab")})</span>
        </a>
        <div className="mt-0.5 flex flex-wrap gap-x-2 text-xs text-[var(--text-muted)]">
          {article.press && <span>{article.press}</span>}
          <time dateTime={article.publishedAt}>{formatPublishedAt(article.publishedAt)}</time>
        </div>
      </div>
    </li>
  );
}
