import { readFileSync } from "node:fs";
import path from "node:path";
import { KOREA_SIDO } from "@/components/map/koreaSido.data";
import type { MapRegion } from "@/lib/queries/useMapRegions";
import { emdSidoCodes, resolveRecipientRegions, unmappedParts } from "./recipientRegions";

// 실제로 배포되는 경계 파일로 검증한다
const load = (file: string): MapRegion[] =>
  JSON.parse(readFileSync(path.join(__dirname, "../../public/map", file), "utf8")).regions;
const sigungu = load("sigungu.json");
const emd = load("emd/41.json");

const resolve = (names: string[], originalRegion = names.join(",")) =>
  resolveRecipientRegions({ names, originalRegion, sidos: KOREA_SIDO, sigungu, emd });

describe("resolveRecipientRegions", () => {
  it("시군구 하나를 그린다", () => {
    const { shapes, missing } = resolve(["경상남도 함안군"]);
    expect(shapes).toHaveLength(1);
    expect(missing).toEqual([]);
  });

  it("시도 전체는 그 시도의 모든 시군구로 그린다", () => {
    const keys = resolve(["서울특별시"], "서울특별시 전체").shapes.map((s) => s.key);
    expect(keys).toHaveLength(25);
    expect(keys.every((k) => k.startsWith("11"))).toBe(true);
  });

  it("구가 있는 시 전체는 그 시의 구들로 그린다", () => {
    const keys = resolve(["경기도 수원시"]).shapes.map((s) => s.key);
    expect(keys).toHaveLength(4);
    expect(keys.every((k) => k.startsWith("4111"))).toBe(true);
  });

  it("읍면동은 속한 시군구의 상자를 확대 영역으로 쓴다", () => {
    const town = emd.find((r) => r.n.startsWith("경기도 양평군 "))!;
    const [shape] = resolve([town.n]).shapes;
    expect(shape.key).toBe(town.c);
    expect(shape.box).toEqual(sigungu.find((r) => r.c === town.c.slice(0, 5))!.b);
  });

  it("경계를 못 찾는 지역은 넓혀 그리지 않고 이름을 남긴다", () => {
    const { shapes, missing } = resolve(["경상남도 함안군", "경기도 없는군"]);
    expect(shapes).toHaveLength(1);
    expect(missing).toEqual(["경기도 없는군"]);
  });
});

describe("unmappedParts", () => {
  it("통합 전 시도명만 다른 원문은 빠진 것으로 보지 않는다", () => {
    expect(unmappedParts("전라남도 무안군", ["전남광주통합특별시 무안군"])).toEqual([]);
  });

  it("개편으로 이름이 바뀐 옛 지역은 빠진 것으로 보지 않는다", () => {
    expect(unmappedParts("전라남도 전체", ["전남광주통합특별시"])).toEqual([]);
    expect(unmappedParts("인천광역시 서구", ["인천광역시 서해구", "인천광역시 검단구"])).toEqual([]);
  });

  it("상위 구역으로만 매핑된 원문은 남긴다", () => {
    expect(unmappedParts("경기도 양평군 양서면 가나리,", ["경기도 양평군 양서면"])).toEqual([
      "경기도 양평군 양서면 가나리",
    ]);
  });
});

describe("emdSidoCodes", () => {
  it("읍면동이 있는 시도의 파일만 고른다", () => {
    expect(emdSidoCodes(["경기도 양평군 양서면", "경기도 수원시", "서울특별시"], KOREA_SIDO, sigungu)).toEqual(["41"]);
  });
});
