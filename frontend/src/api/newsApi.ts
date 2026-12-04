import instance from "./axios";
import { ZEventNews, type EventNews } from "@/types/news";

/** 사건 관련 기사. sn 은 사건 상세의 representativeSn. 처음 열리는 사건이면 서버가 이 요청 안에서 찾아 1~3초 걸릴 수 있다. */
export async function fetchEventNews(sn: number): Promise<EventNews> {
  const res = await instance.get(`/api/v1/news/events/${sn}`, {
    headers: { "X-Auth-Required": "false" },
  });
  return ZEventNews.parse(res.data.data);
}
