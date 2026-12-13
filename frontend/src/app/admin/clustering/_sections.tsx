"use client";

import { Fragment, useState } from "react";
import { isAxiosError } from "axios";
import type {
  ClusteringAlertSummary,
  ClusteringDailyScoreAlert,
  ClusteringDailyScoreDay,
  ClusteringDailyScoreDisagreementsResponse,
  DisagreementKind,
  HumanLabel,
  JudgeVerdict,
} from "@/api/clusteringAdminApi";
import {
  useClusteringDailyCheckAlerts,
  useClusteringDailyChecks,
  useClusteringDailyScoreDisagreements,
  useClusteringDailyScores,
} from "@/lib/queries/useClusteringAdmin";
import { DAILY_SCORE_COLUMNS, canExpandDailyScore, dailyScoreCells, formatDateTime, formatNumber, samplingNote } from "./_format";

// 구조 검사·일일 채점 영역과, 평가 셋 라벨 화면이 함께 쓰는 표시 부품.

const TABLE = "w-full text-sm border-collapse";
const TH = "px-3 py-2 text-left font-medium text-[var(--text-muted)] border-b border-[var(--line)] whitespace-nowrap";
const TD = "px-3 py-2 border-b border-[var(--line)] align-top whitespace-nowrap";

export function Section({ title, description, children }: { title: string; description?: string; children: React.ReactNode }) {
  return (
    <section className="bg-[var(--surface)] border border-[var(--line)] rounded-[var(--radius-compact)] p-4 space-y-3">
      <div>
        <h2 className="text-base font-semibold text-[var(--ink)]">{title}</h2>
        {description && <p className="text-xs text-[var(--text-muted)] mt-1">{description}</p>}
      </div>
      {children}
    </section>
  );
}

// 실패하면 서버가 준 이유(예: 조회 범위 오류)를 함께 보인다. 이유가 없으면 고정 문구만
export function QueryState({ isLoading, error }: { isLoading: boolean; error: unknown }) {
  if (isLoading) return <p className="text-sm text-[var(--text-muted)]">불러오는 중…</p>;
  if (!error) return null;
  const message = isAxiosError(error) ? (error.response?.data as { message?: string } | undefined)?.message : undefined;
  return <p className="text-sm text-[var(--coral)]">불러오지 못했습니다.{message ? ` (${message})` : ""}</p>;
}

// fluid 면 최소·최대 너비 없이 칸 너비에 맞춰 줄바꿈한다(칸 비율을 고정한 표에서 쓴다)
export function AlertCell({ alert, fluid = false }: { alert: ClusteringAlertSummary; fluid?: boolean }) {
  if (alert.message === null) {
    return <span className="text-[var(--text-muted)]">#{alert.id} · 원문 없음</span>;
  }
  return (
    <div className={`space-y-1 whitespace-normal ${fluid ? "[overflow-wrap:anywhere]" : "min-w-[16rem] max-w-[28rem]"}`}>
      <div className="text-xs text-[var(--text-muted)]">
        #{alert.id} · {formatDateTime(alert.sentAt)} · {alert.type ?? "-"}
      </div>
      <div className="text-[var(--text-body)]">{alert.message}</div>
    </div>
  );
}

export const HUMAN_LABEL_OPTIONS: { value: HumanLabel; label: string }[] = [
  { value: "SAME", label: "같은 사건" },
  { value: "DIFF", label: "다른 사건" },
  { value: "UNSURE", label: "모르겠음" },
];

/** 구조 검사(매일 00:30) — 미배정·임베딩 없음이 있는 날을 강조한다. */
export function DailyChecksSection({ from, to }: { from: string; to: string }) {
  const { data, isLoading, error } = useClusteringDailyChecks(from, to);
  // 펼친 날짜 하나. 강조된(문제 있는) 날만 펼칠 수 있고, 다시 누르면 접힌다
  const [openDate, setOpenDate] = useState<string | null>(null);
  return (
    <Section title="구조 검사 (매일 00:30)" description="미배정이나 임베딩 없음이 있는 날은 강조되고, 누르면 그날의 문제 알림이 아래에 펼쳐집니다. 검사가 돌지 않은 날은 '기록 없음'입니다.">
      <QueryState isLoading={isLoading} error={error} />
      {data && (
        <div className="overflow-x-auto">
          <table className={TABLE}>
            <thead>
              <tr>
                <th className={TH}>날짜</th>
                <th className={TH}>사건 알림</th>
                <th className={TH}>미배정</th>
                <th className={TH}>임베딩 없음</th>
              </tr>
            </thead>
            <tbody>
              {data.days.map((d) => {
                const expandable = d.recorded && !!d.attention;
                const open = expandable && openDate === d.date;
                return (
                  <Fragment key={d.date}>
                    <tr
                      className={`${!d.recorded ? "text-[var(--text-muted)]" : d.attention ? "bg-[var(--coral-soft)] font-medium" : ""} ${expandable ? "cursor-pointer hover:brightness-95" : ""}`}
                      onClick={expandable ? () => setOpenDate(open ? null : d.date) : undefined}
                    >
                      <td className={TD}>
                        {expandable ? (
                          // 키보드·화면 읽기 프로그램은 이 버튼으로 펼친다(행 클릭은 마우스 편의). 클릭이 행으로 번져 두 번 토글되지 않게 막는다
                          <button
                            type="button"
                            aria-expanded={open}
                            aria-controls={`daily-check-alerts-${d.date}`}
                            onClick={(e) => { e.stopPropagation(); setOpenDate(open ? null : d.date); }}
                            className="font-medium hover:underline"
                          >
                            <span aria-hidden="true">{open ? "▾ " : "▸ "}</span>
                            {d.date}
                          </button>
                        ) : (
                          d.date
                        )}
                      </td>
                      {d.recorded ? (
                        <>
                          <td className={TD}>{formatNumber(d.incidentCount)}</td>
                          <td className={TD}>{formatNumber(d.unassignedCount)}</td>
                          <td className={TD}>{formatNumber(d.noEmbeddingCount)}</td>
                        </>
                      ) : (
                        <td className={TD} colSpan={3}>기록 없음</td>
                      )}
                    </tr>
                    {open && (
                      <tr id={`daily-check-alerts-${d.date}`}>
                        <td colSpan={4} className="px-3 py-3 border-b border-[var(--line)] bg-[var(--canvas)]">
                          <DailyCheckAlerts date={d.date} />
                        </td>
                      </tr>
                    )}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Section>
  );
}

// 구조 검사 행 아래 펼침 — 그날의 문제 알림만(미배정·임베딩 없음). 이벤트 번호는 사건 상세를 새 탭으로 연다
function DailyCheckAlerts({ date }: { date: string }) {
  const { data, isLoading, error } = useClusteringDailyCheckAlerts(date);
  return (
    <div className="space-y-2 whitespace-normal">
      <p className="text-xs text-[var(--text-muted)]">
        지금 조회한 목록입니다. 위 숫자는 검사 당시 값이라, 그 뒤 배정되거나 임베딩이 채워진 알림은 여기에 없습니다.
      </p>
      <QueryState isLoading={isLoading} error={error} />
      {data && data.alerts.length === 0 && (
        <p className="text-sm text-[var(--text-muted)]">지금은 문제 알림이 없습니다.</p>
      )}
      {data && data.alerts.length > 0 && (
        <ul className="space-y-2">
          {data.alerts.map((a) => (
            <li key={a.id} className="rounded-[var(--radius-compact)] border border-[var(--line)] bg-[var(--surface)] p-3 space-y-1">
              <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--text-muted)]">
                <span>#{a.id}</span>
                <span>{formatDateTime(a.sentAt)}</span>
                <span>{a.type ?? "-"}</span>
                {a.unassigned && <span className="rounded-[var(--radius-pill)] bg-[var(--coral-soft)] px-2 py-0.5 text-[var(--coral)]">미배정</span>}
                {a.noEmbedding && <span className="rounded-[var(--radius-pill)] bg-[var(--blue-soft)] px-2 py-0.5 text-[var(--blue)]">임베딩 없음</span>}
                {a.eventId !== null ? (
                  <a href={`/events/${a.eventId}`} target="_blank" rel="noopener noreferrer" className="text-[var(--blue)] hover:underline">
                    사건 #{a.eventId}
                  </a>
                ) : (
                  <span>사건 없음</span>
                )}
                {a.mergeMethod && <span>묶인 방식 {a.mergeMethod}</span>}
              </div>
              {a.message === null ? (
                <div className="text-sm text-[var(--text-muted)]">원문 없음</div>
              ) : (
                // 공백 없는 긴 URL 이 칸 최소 폭을 늘려 표 전체가 옆으로 밀리지 않게 끊는다
                <div className="text-sm text-[var(--text-body)] [overflow-wrap:anywhere]">{a.message}</div>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

const KIND_BADGE: Record<DisagreementKind, { label: string; className: string }> = {
  OVER_MERGED: { label: "과병합", className: "bg-[var(--coral-soft)] text-[var(--coral)]" },
  MISSED: { label: "과소병합", className: "bg-[var(--blue-soft)] text-[var(--blue)]" },
};

const VERDICT_LABEL: Record<JudgeVerdict, string> = { SAME: "같은 사건", DIFF: "다른 사건" };

/** 일일 채점 — LLM 판사가 판정한 쌍의 과병합·과소병합 건수. 그런 쌍이 있는 날만 펼쳐서 두 알림 원문을 본다. */
export function DailyScoresSection({ from, to }: { from: string; to: string }) {
  const { data, isLoading, error } = useClusteringDailyScores(from, to);
  // 펼친 날짜 하나. 다시 누르면 접힌다
  const [openDate, setOpenDate] = useState<string | null>(null);
  const pairs = useClusteringDailyScoreDisagreements(openDate);
  return (
    <Section
      title="일일 채점 (LLM 판사)"
      description="LLM 판사가 매긴 값이라 정답이 아니라 참고용입니다. 과병합·과소병합 건수는 판정한 쌍 수와 함께 보세요. 후보 쌍이 300개를 넘는 날은 300개만 무작위로 골라 판정해, 건수도 그 안에서 센 값입니다."
    >
      <QueryState isLoading={isLoading} error={error} />
      {data && (
        <div className="overflow-x-auto">
          <table className={TABLE}>
            <thead>
              <tr>
                <th className={TH}>날짜</th>
                {DAILY_SCORE_COLUMNS.map((c) => (
                  <th key={c.header} className={TH}>{c.header}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.days.map((d) => {
                const cells = dailyScoreCells(d);
                const expandable = canExpandDailyScore(d);
                const open = expandable && openDate === d.date;
                const toggle = () => setOpenDate(open ? null : d.date);
                return (
                  <Fragment key={d.date}>
                    <tr
                      className={`${cells === null ? "text-[var(--text-muted)]" : ""} ${expandable ? "cursor-pointer hover:brightness-95" : ""}`}
                      onClick={expandable ? toggle : undefined}
                    >
                      <td className={TD}>
                        {expandable ? (
                          // 키보드·화면 읽기 프로그램은 이 버튼으로 펼친다(행 클릭은 마우스 편의). 클릭이 행으로 번져 두 번 토글되지 않게 막는다
                          <button
                            type="button"
                            aria-expanded={open}
                            aria-controls={`daily-score-pairs-${d.date}`}
                            onClick={(e) => { e.stopPropagation(); toggle(); }}
                            className="font-medium hover:underline"
                          >
                            <span aria-hidden="true">{open ? "▾ " : "▸ "}</span>
                            {d.date}
                          </button>
                        ) : (
                          d.date
                        )}
                      </td>
                      {cells === null ? (
                        <td className={TD} colSpan={DAILY_SCORE_COLUMNS.length}>-</td>
                      ) : (
                        DAILY_SCORE_COLUMNS.map((c, i) => <td key={c.header} className={TD}>{cells[i]}</td>)
                      )}
                    </tr>
                    {open && (
                      <tr id={`daily-score-pairs-${d.date}`}>
                        <td colSpan={DAILY_SCORE_COLUMNS.length + 1} className="px-3 py-3 border-b border-[var(--line)] bg-[var(--canvas)]">
                          <DailyScorePairs day={d} data={pairs.data} isLoading={pairs.isLoading} error={pairs.error} />
                        </td>
                      </tr>
                    )}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Section>
  );
}

// 일일 채점 행 아래 펼침 — 그날 과병합·과소병합 쌍. 좁은 화면에서 표가 옆으로 밀려도 화면 안에 붙어 읽히게 한다
function DailyScorePairs({
  day,
  data,
  isLoading,
  error,
}: {
  day: ClusteringDailyScoreDay;
  data: ClusteringDailyScoreDisagreementsResponse | undefined;
  isLoading: boolean;
  error: unknown;
}) {
  const note = samplingNote(day);
  return (
    <div className="sticky left-3 max-w-[calc(100vw-6rem)] space-y-2 whitespace-normal">
      {note && <p className="text-xs text-[var(--text-muted)]">{note}</p>}
      <p className="text-xs text-[var(--text-muted)]">
        맞게 묶음 {formatNumber(day.correctlyMerged)} · 모르겠음 {formatNumber(day.unsureCount)} · 형식 실패 {formatNumber(day.formatFailureCount)}
      </p>
      <QueryState isLoading={isLoading} error={error} />
      {data && data.pairs.length === 0 && <p className="text-sm text-[var(--text-muted)]">쌍이 없습니다.</p>}
      {data && data.pairs.length > 0 && (
        <ul className="space-y-2">
          {data.pairs.map((p) => (
            <li key={`${p.alertA.id}-${p.alertB.id}`} className="rounded-[var(--radius-compact)] border border-[var(--line)] bg-[var(--surface)] p-3 space-y-2">
              <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--text-muted)]">
                <span className={`rounded-[var(--radius-pill)] px-2 py-0.5 ${KIND_BADGE[p.kind].className}`}>{KIND_BADGE[p.kind].label}</span>
                <span>판사 판정: {VERDICT_LABEL[p.judgeVerdict]}</span>
              </div>
              <div className="grid gap-3 text-sm md:grid-cols-2">
                <ScoredAlert alert={p.alertA} eventId={p.eventA} />
                <ScoredAlert alert={p.alertB} eventId={p.eventB} />
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

// 쌍의 알림 하나와 시스템이 배정한 사건. 사건 번호는 사건 상세를 새 탭으로 연다
function ScoredAlert({ alert, eventId }: { alert: ClusteringDailyScoreAlert; eventId: number | null }) {
  return (
    <div className="min-w-0 space-y-1 [overflow-wrap:anywhere]">
      <div className="text-xs text-[var(--text-muted)]">
        #{alert.id} · {formatDateTime(alert.sentAt)} · {alert.disasterType ?? "-"}
      </div>
      <div className="text-xs text-[var(--text-muted)]">{alert.regionNames.length > 0 ? alert.regionNames.join(", ") : "-"}</div>
      {alert.body === null ? (
        <div className="text-[var(--text-muted)]">원문 없음</div>
      ) : (
        <div className="text-[var(--text-body)]">{alert.body}</div>
      )}
      <div className="text-xs">
        {eventId === null ? (
          <span className="text-[var(--text-muted)]">시스템 배정: 미배정</span>
        ) : (
          <a href={`/events/${eventId}`} target="_blank" rel="noopener noreferrer" className="text-[var(--blue)] hover:underline">
            시스템 배정: 사건 #{eventId}
          </a>
        )}
      </div>
    </div>
  );
}
