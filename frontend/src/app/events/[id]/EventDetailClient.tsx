"use client";

import { useState, useMemo } from "react";
import dynamic from "next/dynamic";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useEvent } from "@/lib/queries/useEvents";
import { useSigungu } from "@/lib/queries/useAlerts";
import { useEventNews } from "@/lib/queries/useEventNews";
import { useLanguageStore } from "@/store/languageStore";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";
import { disasterTypeChipStyle } from "@/ui/disasterTypeColor";
import { formatEventPeriod } from "@/utils/eventDate";
import { REPETITIVE_TYPES } from "@/constants/eventTypes";
import { unionRegionNames } from "@/lib/recipientRegions";
import type { EventAlertItem } from "@/types/events";
import PermalinkCopy from "@/components/PermalinkCopy";
import EventNewsSection from "@/components/EventNewsSection";

// 시도 경계 데이터가 커서 상세 진입 시 초기 JS 에서 분리한다.
const RecipientRegionMap = dynamic(() => import("@/components/map/RecipientRegionMap"), { ssr: false });

// 관련 기사 칸을 본문 오른쪽에 두는 배치(2026-11-29 사용자 결정). 본문 카드 720 + 사이 32 + 기사 칸 340 +
// 좌우 여백 24×2 = 1140px 이 필요하고, 윈도 기본 스크롤바(17px)가 뷰포트 폭에서 빠져도 들어가도록 1157px 부터
// 옆에 둔다. 그보다 좁으면 기사 칸은 수신 지역 지도 아래에 그대로 쌓인다.
// 기사 칸은 1·2행(제목 카드, 타임라인과 수신 지역 지도)에 걸쳐 따라오고, 화면보다 길면 칸 안에서 스크롤된다.
const NEWS_SIDE_LAYOUT =
  "min-[1157px]:grid min-[1157px]:max-w-[1140px] min-[1157px]:grid-cols-[minmax(0,1fr)_340px] min-[1157px]:grid-rows-[auto_1fr] min-[1157px]:items-start min-[1157px]:gap-x-8 min-[1157px]:gap-y-5 min-[1157px]:space-y-0";
const NEWS_SIDE_COLUMN =
  "min-[1157px]:sticky min-[1157px]:top-6 min-[1157px]:col-start-2 min-[1157px]:row-[1/span_2] min-[1157px]:max-h-[calc(100vh-3rem)] min-[1157px]:overflow-y-auto";

function splitRegion(name?: string | null) {
  const parts = (name ?? "").trim().split(/\s+/);
  return { sido: parts[0] || "", sigungu: parts.slice(1).join(" ") };
}

/**
 * @param eventId 기록관(/archive/events/[sn])처럼 주소에 사건 ID 가 없는 곳에서 그릴 때 넘긴다.
 *                없으면 기존처럼 /events/[id] 의 경로 파라미터를 쓴다.
 */
export default function EventDetailClient({ eventId }: { eventId?: number } = {}) {
  const params = useParams<{ id: string }>();
  const id = eventId ?? Number(params.id);
  const lang = useLanguageStore((s) => s.language);
  const { t } = useTranslation();
  const { data, isLoading } = useEvent(id, lang);
  const { data: news } = useEventNews(data?.missingPerson ? undefined : data?.representativeSn);
  // 반복형 유형의 날짜별 타임라인은 처음부터 모두 펼쳐 둔다 — 접은 날짜만 기억한다
  const [collapsedDates, setCollapsedDates] = useState<Set<string>>(new Set());
  const allExpanded = collapsedDates.size === 0;

  // 대표 지역명 번역: 시도는 t("metros"), 시군구는 /districts/sigungu 응답으로 매핑.
  // sido는 useEvent 응답에서 파생되므로(이벤트→지역 조회 순서 자체는 불가피한 의존관계),
  // 원래는 fetchSigungu를 useEffect에서 직접 호출했으나 React Query 캐시를 타지 않아
  // 같은 시/도의 이벤트를 여러 개 넘나들 때마다 매번 재요청됐다. staleTime: Infinity인
  // useSigungu 훅으로 바꿔 동일 시/도+언어 조합은 최초 1회만 요청되도록 함.
  const { sido: primarySido, sigungu: primarySigungu } = useMemo(
    () => splitRegion(data?.primaryRegionName),
    [data]
  );
  const { data: sigunguList } = useSigungu(
    lang !== "ko" && primarySido && primarySigungu ? primarySido : undefined,
    lang
  );
  const sigunguMap = useMemo(() => {
    const map = new Map<string, string>();
    (sigunguList ?? []).forEach((s) => { if (s.translatedName) map.set(s.name, s.translatedName); });
    return map;
  }, [sigunguList]);

  const regionDisplay = useMemo(() => {
    const name = data?.primaryRegionName;
    if (!name) return "";
    if (lang === "ko") return name;
    const { sido, sigungu } = splitRegion(name);
    const tSido = t(`metros.${sido}`, { defaultValue: sido });
    if (!sigungu) return tSido;
    return `${tSido} ${sigunguMap.get(sigungu) ?? sigungu}`;
  }, [data, lang, t, sigunguMap]);

  const isRepetitive = useMemo(
    () => !!data?.primaryDisasterType && REPETITIVE_TYPES.has(data.primaryDisasterType),
    [data]
  );

  const timelineGroups = useMemo(() => {
    if (!data?.timeline) return [];
    if (!isRepetitive) return [{ date: null, items: data.timeline }];

    const map = new Map<string, EventAlertItem[]>();
    for (const item of data.timeline) {
      const d = item.createdAt.slice(0, 10);
      if (!map.has(d)) map.set(d, []);
      map.get(d)!.push(item);
    }
    return Array.from(map.entries()).map(([date, items]) => ({ date, items }));
  }, [data, isRepetitive]);

  // 지도는 한국어 지역명으로 경계를 찾으므로 translatedRegionNames 를 쓰지 않는다
  const recipientNames = useMemo(() => unionRegionNames(data?.timeline ?? []), [data]);

  const toggleDate = (date: string) => {
    setCollapsedDates((prev) => {
      const next = new Set(prev);
      if (next.has(date)) next.delete(date);
      else next.add(date);
      return next;
    });
  };

  if (isLoading) return <main className="py-8 text-center text-[13px] text-[var(--text-muted)]">{t("loading")}</main>;
  if (!data) return <main className="py-8 text-center text-[13px] text-[var(--text-muted)]">{t("events.notFound")}</main>;

  const title = data.translatedTitle ?? data.eventTitle;
  const period = formatEventPeriod(data.firstAlertAt, data.lastAlertAt, { sameDay: t("events.sameDay"), daysSpan: t("events.daysSpan") });
  // 실종자 사건은 처음부터, 그 밖에 HIDDEN 이면 응답 뒤에 칸을 두지 않는다. 응답 전에는 칸을 잡아 두어 본문이 밀리지 않게 한다
  const sn = data.representativeSn;
  const showNews = sn != null && !data.missingPerson && news?.status !== "HIDDEN";

  return (
    <main className="bg-[var(--canvas)] min-h-[calc(100vh-48px)]">
      <div className={`mx-auto max-w-3xl space-y-5 px-4 py-8 sm:px-6 ${showNews ? NEWS_SIDE_LAYOUT : ""}`}>
      {/* 헤더 */}
      <div className="space-y-3 rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-5 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
        <div className="flex items-start justify-between gap-3">
          <h1 className="flex-1 text-xl font-bold leading-snug tracking-tight text-[var(--ink)]">{title}</h1>
          <span
            className={`shrink-0 rounded-[var(--radius-pill)] px-2 py-0.5 text-xs font-medium ${
              data.active ? "bg-[var(--coral-soft)] text-[#c0473b]" : "bg-[#eef1f5] text-[var(--text-muted)]"
            }`}
          >
            {data.active ? t("events.badgeActive") : t("events.badgePast")}
          </span>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          {data.primaryDisasterType && (
            <span style={disasterTypeChipStyle(data.primaryDisasterType)} className="rounded-[var(--radius-pill)] px-2 py-0.5 font-medium">
              {t(`disasterTypes.${data.primaryDisasterType}`, { defaultValue: data.primaryDisasterType })}
            </span>
          )}
          {data.primaryRegionName && (
            <span className="inline-flex items-center gap-1 rounded-[var(--radius-pill)] bg-[#eef1f5] px-2 py-0.5 font-medium text-[var(--text-muted)]">
              <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                <path d="M20 10c0 6-8 12-8 12s-8-6-8-12a8 8 0 0 1 16 0z" />
                <circle cx="12" cy="10" r="3" />
              </svg>
              {regionDisplay}
            </span>
          )}
          <span className="inline-flex items-center gap-1 rounded-[var(--radius-pill)] bg-[#eef1f5] px-2 py-0.5 font-medium text-[var(--text-muted)]">
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <path d="M4 4h16v12H7l-3 3V4z" />
            </svg>
            {t("events.relatedCount")} {data.alertCount}{t("alertList.countUnit")}
          </span>
          <span className="text-[var(--text-subtle)]">{period}</span>
        </div>
        {/* 사건 ID 는 백필 때 바뀌므로, 공유용으로는 대표 알림 sn 기반 고정 주소를 복사한다(FR-004) */}
        {data.representativeSn != null && (
          <PermalinkCopy path={`/archive/events/${data.representativeSn}`} />
        )}
      </div>

      {/* 타임라인과 수신 지역 지도. 한 칸에 묶어 기사 칸이 길어도 둘 사이가 벌어지지 않게 한다 */}
      <div className="min-w-0 space-y-5">
      <section className="space-y-3 rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-4 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
        <div className="flex items-center justify-between">
          <h2 className="font-semibold text-[var(--ink)]">{t("events.timelineTitle")}</h2>
          {isRepetitive && (
            <button
              className="text-xs font-medium text-[var(--blue)] hover:underline"
              onClick={() => {
                setCollapsedDates(allExpanded ? new Set(timelineGroups.map((g) => g.date!)) : new Set());
              }}
            >
              {allExpanded ? t("events.collapseAll") : t("events.expandAll")}
            </button>
          )}
        </div>

        <div className="relative">
          {timelineGroups.map((group, gi) => {
            if (group.date === null) {
              return group.items.map((item, i) => (
                <TimelineNode key={item.alertId} item={item} isLast={i === group.items.length - 1} lang={lang} t={t} />
              ));
            }

            const isOpen = !collapsedDates.has(group.date);
            const dateLabel = group.date.slice(2).replace(/-/g, "/");
            return (
              <div key={group.date} className="mb-2">
                <button
                  className="flex w-full items-center gap-2 rounded-[var(--radius-control)] px-2 py-1 text-left hover:bg-[var(--blue-soft)]"
                  onClick={() => toggleDate(group.date!)}
                >
                  <svg
                    className={`shrink-0 text-[var(--text-subtle)] transition-transform ${isOpen ? "rotate-90" : ""}`}
                    width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"
                  >
                    <path d="m9 6 6 6-6 6" />
                  </svg>
                  <span className="text-sm font-medium text-[var(--text-body)]">
                    {dateLabel} ({group.items.length}{t("alertList.countUnit")})
                  </span>
                </button>
                {isOpen && (
                  <div className="ml-4 mt-1 space-y-1 border-l-2 border-[var(--line)] pl-3">
                    {group.items.map((item, i) => (
                      <TimelineNode
                        key={item.alertId}
                        item={item}
                        isLast={gi === timelineGroups.length - 1 && i === group.items.length - 1}
                        lang={lang}
                        t={t}
                      />
                    ))}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      </section>
      {recipientNames.length > 0 && <RecipientRegionMap names={recipientNames} note={t("events.recipientNote")} />}
      </div>
      {showNews && <EventNewsSection sn={sn} className={NEWS_SIDE_COLUMN} />}
      </div>
    </main>
  );
}

function TimelineNode({
  item,
  isLast,
  lang,
  t,
}: {
  item: EventAlertItem;
  isLast: boolean;
  lang: string;
  t: TFunction;
}) {
  const dt = new Date(item.createdAt);
  const timeStr = `${String(dt.getFullYear()).slice(2)}/${String(dt.getMonth() + 1).padStart(2, "0")}/${String(dt.getDate()).padStart(2, "0")} ${String(dt.getHours()).padStart(2, "0")}:${String(dt.getMinutes()).padStart(2, "0")}`;

  const message =
    lang !== "ko" && item.translatedMessage ? item.translatedMessage : item.message;
  const type =
    lang !== "ko" && item.translatedType
      ? item.translatedType
      : t(`disasterTypes.${item.disasterType}`, { defaultValue: item.disasterType });
  const regions =
    lang !== "ko" && item.translatedRegionNames?.length
      ? item.translatedRegionNames
      : item.regionNames;

  return (
    <Link
      href={`/alerts/${item.alertId}?source=OFFICIAL`}
      className={`flex gap-3 group ${isLast ? "" : "mb-3"}`}
    >
      <div className="flex flex-col items-center">
        <div className="w-2.5 h-2.5 rounded-full bg-[#9db4f5] mt-1 shrink-0 group-hover:bg-[var(--blue)] transition-colors" />
        {!isLast && <div className="w-0.5 bg-[var(--line)] flex-1 mt-1" />}
      </div>
      <div className="flex-1 pb-3">
        <div className="text-xs text-[var(--text-subtle)] mb-0.5">{timeStr}</div>
        {(type || regions.length > 0) && (
          <div className="flex flex-wrap gap-1 mb-1 text-xs">
            {type && (
              <span className="text-[var(--text-muted)]">{type}</span>
            )}
            {regions.length > 0 && (
              <span className="text-[var(--text-subtle)]">{regions.join(", ")}</span>
            )}
          </div>
        )}
        <p className="text-sm text-[var(--text-body)] leading-relaxed group-hover:text-[var(--blue)] transition-colors line-clamp-3">
          {message}
        </p>
      </div>
    </Link>
  );
}
