"use client";

import { useState } from "react";
import { clampEnd, clampStart, defaultRange } from "./_format";
import { DailyChecksSection, DailyScoresSection } from "./_sections";

// 클러스터링 운영 검증 관리자 화면. 일일 구조 검사와 일일 채점(LLM 판사 건수) 결과를 읽기만 한다.
// 관리자 확인과 화면 사이 탭은 layout.tsx 가 맡는다 — 이 화면은 ADMIN 일 때만 마운트된다.

const INPUT = "border border-[var(--line)] rounded-[var(--radius-control)] px-2 py-1 bg-[var(--surface)] text-[var(--text-body)]";

export default function ClusteringAdminPage() {
  const [range, setRange] = useState(defaultRange);

  // 바꾼 쪽은 그대로 두고 반대쪽을 맞춘다 — 시작 ≤ 끝, 길이 366일 이하(서버 상한과 같다)
  const changeFrom = (from: string) => from && setRange((r) => ({ from, to: clampEnd(from, r.to) }));
  const changeTo = (to: string) => to && setRange((r) => ({ from: clampStart(r.from, to), to }));

  return (
    <>
      <div className="space-y-2">
        <h1 className="text-xl font-bold text-[var(--ink)]">클러스터링 검증</h1>
        <div className="flex flex-wrap items-center gap-2 text-sm">
          <label className="text-[var(--text-muted)]" htmlFor="range-from">기간</label>
          <input id="range-from" type="date" value={range.from} onChange={(e) => changeFrom(e.target.value)} className={INPUT} />
          <span className="text-[var(--text-muted)]">~</span>
          <input aria-label="기간 끝" type="date" value={range.to} onChange={(e) => changeTo(e.target.value)} className={INPUT} />
        </div>
      </div>
      <DailyChecksSection from={range.from} to={range.to} />
      <DailyScoresSection from={range.from} to={range.to} />
    </>
  );
}
