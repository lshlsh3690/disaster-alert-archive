import instance from "./axios";
import { withdrawMember } from "./memberApi";

it("탈퇴는 로그인이 필요한 DELETE /api/v1/members/{id} 요청이다", async () => {
  const sent: { method?: string; url?: string; authRequired?: unknown }[] = [];
  instance.defaults.adapter = async (config) => {
    sent.push({ method: config.method, url: config.url, authRequired: config.headers?.["X-Auth-Required"] });
    return { data: "", status: 204, statusText: "No Content", headers: {}, config };
  };

  await withdrawMember(7);

  expect(sent).toEqual([{ method: "delete", url: "/api/v1/members/7", authRequired: "true" }]);
});
