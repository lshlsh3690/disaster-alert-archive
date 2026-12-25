import { z } from "zod";

/** 사건 관련 기사 응답(GET /api/v1/news/events/{sn}, specs/010-news-event-link/contracts/news-api.md). */
export const ZEventNewsStatus = z.enum(["FOUND", "NONE", "UNAVAILABLE", "HIDDEN"]);
export type EventNewsStatus = z.infer<typeof ZEventNewsStatus>;

/** 기사 1건. 관련도 점수·순위는 서버가 보내지 않는다(FR-006). publishedAt 은 오프셋 없는 KST 시각. */
export const ZEventNewsArticle = z.object({
  title: z.string(),
  press: z.string().nullable(),
  publishedAt: z.string(),
  url: z.string(),
  // 기사 사진 주소(연합뉴스 서버). 사진이 없는 기사는 null
  imageUrl: z.string().nullable().optional(),
});
export type EventNewsArticle = z.infer<typeof ZEventNewsArticle>;

export const ZEventNews = z.object({
  representativeSn: z.number().nullable(),
  status: ZEventNewsStatus,
  source: z.string().nullable(),
  searchedAt: z.string().nullable(),
  articles: z.array(ZEventNewsArticle),
  // 기사가 없을 때 여는 뉴스 검색 주소. 백엔드 배포 순서와 무관하게 깨지지 않게 optional
  searchUrl: z.string().nullable().optional(),
});
export type EventNews = z.infer<typeof ZEventNews>;
