"use client";

import { useState } from "react";
import { clampEnd, clampStart, defaultRange } from "./_format";

// 검증 화면과 일일 채점 화면이 함께 쓰는 기간 선택. 시작 ≤ 끝, 길이 366일 이하(서버 상한과 같다)로 맞춘다.

const INPUT = "border border-[var(--line)] rounded-[var(--radius-control)] px-2 py-1 bg-[var(--surface)] text-[var(--text-body)]";

/** 기간 상태. 바꾼 쪽은 그대로 두고 반대쪽을 맞춘다. */
export function useDateRange() {
  const [range, setRange] = useState(defaultRange);
  const changeFrom = (from: string) => from && setRange((r) => ({ from, to: clampEnd(from, r.to) }));
  const changeTo = (to: string) => to && setRange((r) => ({ from: clampStart(r.from, to), to }));
  return { range, changeFrom, changeTo };
}

/** 기간 입력 두 칸. */
export function RangeFilter({ range, onFromChange, onToChange }: {
  range: { from: string; to: string };
  onFromChange: (from: string) => void;
  onToChange: (to: string) => void;
}) {
  return (
    <div className="flex flex-wrap items-center gap-2 text-sm">
      <label className="text-[var(--text-muted)]" htmlFor="range-from">기간</label>
      <input id="range-from" type="date" value={range.from} onChange={(e) => onFromChange(e.target.value)} className={INPUT} />
      <span className="text-[var(--text-muted)]">~</span>
      <input aria-label="기간 끝" type="date" value={range.to} onChange={(e) => onToChange(e.target.value)} className={INPUT} />
    </div>
  );
}
