// alertApi.test.ts 와 같은 방식으로 axios 를 가짜로 바꿔, 응답 껍데기 { data: ApiResponse } 에서 무엇을 꺼내는지 본다.
const mockGet = jest.fn();

jest.mock("./axios", () => ({
  __esModule: true,
  default: { get: (...args: unknown[]) => mockGet(...args) },
}));

import { fetchEventNews } from "./newsApi";

function apiResponse(data: unknown) {
  return { data: { success: true, message: "요청이 성공했습니다.", code: 200, data } };
}

describe("fetchEventNews", () => {
  beforeEach(() => {
    mockGet.mockReset();
  });

  it("FOUND 응답은 사건 sn 경로로 요청해 기사 목록을 표시 순서대로 돌려준다", async () => {
    const articles = [
      {
        title: "폭염 속 부산 북구 986가구 정전…3시간여 만에 복구",
        press: "연합뉴스",
        publishedAt: "2026-08-09T21:40:00",
        url: "https://search.naver.com/search.naver?where=news&query=a",
      },
      { title: "부산 북구 정전 복구", press: null, publishedAt: "2026-08-10T08:05:00", url: "https://search.naver.com/search.naver?where=news&query=b" },
    ];
    mockGet.mockResolvedValue(
      apiResponse({ representativeSn: 270090, status: "FOUND", source: "YONHAP", searchedAt: "2026-11-19T14:02:11", articles }),
    );

    const result = await fetchEventNews(270090);

    expect(mockGet).toHaveBeenCalledWith(
      "/api/v1/news/events/270090",
      expect.objectContaining({ headers: expect.objectContaining({ "X-Auth-Required": "false" }) }),
    );
    expect(result.status).toBe("FOUND");
    expect(result.source).toBe("YONHAP");
    expect(result.articles).toEqual(articles);
  });

  it("HIDDEN 응답은 source·searchedAt 이 null 이고 articles 가 비어 있어도 파싱된다", async () => {
    mockGet.mockResolvedValue(
      apiResponse({ representativeSn: 270091, status: "HIDDEN", source: null, searchedAt: null, articles: [] }),
    );

    const result = await fetchEventNews(270091);

    expect(result).toEqual({ representativeSn: 270091, status: "HIDDEN", source: null, searchedAt: null, articles: [] });
  });
});
