import type { Metadata } from "next";
import { loadSupporters } from "@/lib/supportersServer";
import ThanksClient from "./ThanksClient";

// 토큰은 실행 시점에만 있어, 빌드 때 미리 그리면 "보여 줄 수 없음" 화면이 굳는다. 목록 자체는 loadSupporters 가 1시간 캐시한다.
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "후원해 주신 분들 | 재난 안전문자 아카이브",
  description: "재난 안전문자 아카이브를 후원해 주신 분들께 감사드립니다.",
};

export default async function ThanksPage() {
  return <ThanksClient supporters={await loadSupporters()} />;
}
