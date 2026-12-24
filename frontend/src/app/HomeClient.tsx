"use client";

import { useMemo, useState, type KeyboardEvent } from "react";
import dynamic from "next/dynamic";
import Link from "next/link";
import { useDashboardSummary } from "@/lib/queries/useAlerts";
import { useTranslation } from "react-i18next";
import type { MapMode } from "@/components/map/KoreaMap25D";
import type { DashboardSummary } from "@/types/alerts";
import { HOME_PERIODS, kstPeriodRange, type HomePeriod } from "@/lib/kstDate";
import "./dashboard.css";

// 지도 높이: 1440×900 기준 800px. 화면이 낮으면 헤더(64px)와 위아래 여백을 뺀 만큼으로 줄인다.
const MAP_HEIGHT = "clamp(560px, calc(100vh - 100px), 800px)";

// SVG 좌표 데이터 + 집계 로직이 커서 홈 진입 시 초기 JS에서 분리한다.
const KoreaMap25D = dynamic(() => import("@/components/map/KoreaMap25D"), {
  ssr: false,
  loading: () => <div className="dash-map-placeholder" style={{ height: MAP_HEIGHT }} />,
});

const MAP_MODES: MapMode[] = ["sido", "sigungu"];

// 기간별로 상단에 보여 줄 요약 건수 필드
const SUMMARY_COUNTS: Record<HomePeriod, { official: keyof DashboardSummary; user: keyof DashboardSummary }> = {
  today: { official: "todayOfficialCount", user: "todayUserCount" },
  week: { official: "weekOfficialCount", user: "weekUserCount" },
};

// 서버(SSR)와 브라우저의 시간대가 달라도 같은 문자열이 나오게 한국 시간으로 고정한다(하이드레이션 불일치 방지)
const KST_STAMP = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});
function kstStamp(ms: number) {
  const p = Object.fromEntries(KST_STAMP.formatToParts(new Date(ms)).map((x) => [x.type, x.value]));
  return `${p.year}.${p.month}.${p.day} ${p.hour}:${p.minute}`;
}

/**
 * 기간 라디오 그룹의 방향키 조작. 오른쪽·아래는 다음, 왼쪽·위는 이전 기간을 고르고 초점도 함께 옮긴다.
 * <p>예: 최근 7일에서 ← → 오늘 선택 + 오늘 버튼에 초점
 */
function onPeriodKeyDown(e: KeyboardEvent<HTMLButtonElement>, current: HomePeriod, select: (p: HomePeriod) => void) {
  const step = e.key === "ArrowRight" || e.key === "ArrowDown" ? 1 : e.key === "ArrowLeft" || e.key === "ArrowUp" ? -1 : 0;
  if (step === 0) return;
  e.preventDefault();
  const next = HOME_PERIODS[(HOME_PERIODS.indexOf(current) + step + HOME_PERIODS.length) % HOME_PERIODS.length];
  select(next);
  const buttons = e.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>('[role="radio"]');
  buttons?.[HOME_PERIODS.indexOf(next)]?.focus();
}

export default function HomeClient() {
  const { t } = useTranslation();
  const { data, dataUpdatedAt } = useDashboardSummary();
  // 시안대로 시도 보기로 연다 — 지도 위 지역 라벨은 시도 단계에서만 그린다
  const [mode, setMode] = useState<MapMode>("sido");
  const [period, setPeriod] = useState<HomePeriod>("week");

  const now = dataUpdatedAt || Date.now();
  const stamp = useMemo(() => kstStamp(now), [now]);
  const range = useMemo(() => kstPeriodRange(period, now), [period, now]);
  const segLabels: Record<MapMode, string> = { sido: t("dashboard.segSido"), sigungu: t("dashboard.segSigungu") };
  const unit = t("dashboard.count");
  const counts = SUMMARY_COUNTS[period];

  return (
    <main className="dash">
      <div className="dash-stage">
        <div className="dash-map">
          {/* 오늘은 지도의 기본 집계(색 상한 12건 고정)를 쓰고, 최근 7일은 기간을 넘겨 그 기간 최댓값까지 색을 늘린다 */}
          <KoreaMap25D
            height={MAP_HEIGHT}
            mode={mode}
            onModeChange={setMode}
            showModeToggle={false}
            showRegionLabels
            params={period === "today" ? undefined : range}
            countLabel={period === "today" ? undefined : t(`dashboard.summaryAlerts.${period}`)}
          />
        </div>

        <header className="dash-title">
          <p className="dash-eyebrow">{t("nav.dashboard")}</p>
          <h1>{t("dashboard.mapTitle")}</h1>
          <p className="dash-summary">
            {t("dashboard.asOf", { time: stamp })}
            {" · "}
            {/* 건수를 누르면 고른 기간으로 좁힌 목록으로 간다 */}
            <Link href={{ pathname: "/alerts", query: { source: "OFFICIAL", ...range } } as never} prefetch={false}>
              {t(`dashboard.summaryAlerts.${period}`)}{" "}
              <b>
                {data?.[counts.official] ?? 0}
                {unit}
              </b>
            </Link>
            {" · "}
            <Link href={{ pathname: "/alerts", query: { source: "USER", ...range } } as never} prefetch={false}>
              {t(`dashboard.summaryUserReports.${period}`)}{" "}
              <b>
                {data?.[counts.user] ?? 0}
                {unit}
              </b>
            </Link>
          </p>
          <div className="dash-segs">
            <div className="krds-segment dash-seg" role="radiogroup" aria-label={t("dashboard.periodLabel")}>
              {HOME_PERIODS.map((p) => (
                <button
                  key={p}
                  type="button"
                  role="radio"
                  aria-checked={period === p}
                  tabIndex={period === p ? 0 : -1}
                  onClick={() => setPeriod(p)}
                  onKeyDown={(e) => onPeriodKeyDown(e, period, setPeriod)}
                >
                  {t(`dashboard.period.${p}`)}
                </button>
              ))}
            </div>
            <div className="krds-segment dash-seg" role="radiogroup" aria-label={t("dashboard.mapViewLabel")}>
              {MAP_MODES.map((m) => (
                <button key={m} type="button" role="radio" aria-checked={mode === m} onClick={() => setMode(m)}>
                  {segLabels[m]}
                </button>
              ))}
            </div>
          </div>
        </header>
      </div>
    </main>
  );
}
