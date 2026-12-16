"use client";

import { DailyChecksSection } from "./_sections";
import { RangeFilter, useDateRange } from "./_RangeFilter";

// 클러스터링 운영 검증 관리자 화면. 일일 구조 검사 결과를 읽기만 한다. 일일 채점(LLM 판사)은 daily-score 탭에 있다.
// 관리자 확인과 화면 사이 탭은 layout.tsx 가 맡는다 — 이 화면은 ADMIN 일 때만 마운트된다.

export default function ClusteringAdminPage() {
  const { range, changeFrom, changeTo } = useDateRange();
  return (
    <>
      <div className="space-y-2">
        <h1 className="text-xl font-bold text-[var(--ink)]">클러스터링 검증</h1>
        <RangeFilter range={range} onFromChange={changeFrom} onToChange={changeTo} />
      </div>
      <DailyChecksSection from={range.from} to={range.to} />
    </>
  );
}
