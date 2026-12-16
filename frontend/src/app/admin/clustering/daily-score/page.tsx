"use client";

import { DailyScoresSection } from "../_sections";
import { RangeFilter, useDateRange } from "../_RangeFilter";

// 일일 채점 관리자 화면. LLM 판사가 매긴 과병합·과소병합 건수를 날짜별로 읽기만 한다.
// 관리자 확인은 ../layout.tsx 가 맡는다 — 이 화면은 ADMIN 일 때만 마운트된다.

export default function DailyScorePage() {
  const { range, changeFrom, changeTo } = useDateRange();
  return (
    <>
      <div className="space-y-2">
        <h1 className="text-xl font-bold text-[var(--ink)]">일일 채점</h1>
        <RangeFilter range={range} onFromChange={changeFrom} onToChange={changeTo} />
      </div>
      <DailyScoresSection from={range.from} to={range.to} />
    </>
  );
}
