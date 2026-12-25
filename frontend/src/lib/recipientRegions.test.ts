import { readFileSync } from "node:fs";
import path from "node:path";
import { KOREA_SIDO } from "@/components/map/koreaSido.data";
import type { MapRegion } from "@/lib/queries/useMapRegions";
import { emdSidoCodes, resolveRecipientRegions, unionRegionNames, unmappedParts } from "./recipientRegions";

// 실제로 배포되는 경계 파일로 검증한다
const load = (file: string): MapRegion[] =>
  JSON.parse(readFileSync(path.join(__dirname, "../../public/map", file), "utf8")).regions;
const sigungu = load("sigungu.json");
const emd = load("emd/41.json");
const emd51 = load("emd/51.json");
const emd52 = load("emd/52.json");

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

describe("전북 개편 전 문자", () => {
  it.each(["전라북도", "전라북도 전주시", "전라북도 전주시 완산구", "전라북도 완주군"])("%s 는 지금 경계로 그린다", (name) => {
    const { shapes, missing } = resolve([name]);
    expect(shapes.length).toBeGreaterThan(0);
    expect(shapes.every((s) => s.key.startsWith("52"))).toBe(true);
    expect(missing).toEqual([]);
  });

  it("다른 시도와 함께 와도 빠지지 않는다", () => {
    const keys = resolve(["충청남도 서천군", "전라북도 익산시"]).shapes.map((s) => s.key.slice(0, 2));
    expect(keys).toEqual(["44", "52"]);
  });

  it("옛 읍면동 이름은 52 읍면동 파일을 받아 그린다", () => {
    const now = emd52.find((r) => r.n.startsWith("전북특별자치도 완주군 "))!;
    const old = now.n.replace("전북특별자치도", "전라북도");
    expect(emdSidoCodes([old], KOREA_SIDO, sigungu)).toEqual(["52"]);
    const { shapes, missing } = resolveRecipientRegions({
      names: [old],
      originalRegion: old,
      sidos: KOREA_SIDO,
      sigungu,
      emd: emd52,
    });
    expect(shapes.map((s) => s.key)).toEqual([now.c]);
    expect(missing).toEqual([]);
  });

  it("명칭이 옛 이름이고 원문이 지금 이름이어도 빠진 지역으로 안내하지 않는다", () => {
    expect(resolve(["전라북도"], "전북특별자치도 전체").missing).toEqual([]);
  });

  it("강원도 옛 이름도 지금 경계로 그린다", () => {
    const { shapes, missing } = resolve(["강원도 평창군"]);
    expect(shapes.map((s) => s.key.slice(0, 2))).toEqual(["51"]);
    expect(missing).toEqual([]);
  });

  it("그리지 못한 옛 지역은 원문 이름 그대로 남긴다", () => {
    expect(resolve(["전라북도 없는군"]).missing).toEqual(["전라북도 없는군"]);
  });
});

describe("parentShapes", () => {
  const town = emd51.find((r) => r.n === "강원특별자치도 평창군 대관령면")!;
  const county = sigungu.find((r) => r.n === "강원특별자치도 평창군")!;
  const resolve51 = (names: string[]) =>
    resolveRecipientRegions({ names, originalRegion: names.join(","), sidos: KOREA_SIDO, sigungu, emd: emd51 });

  it("읍면동만 칠할 때는 속한 시군을 함께 돌려준다", () => {
    const { shapes, parents } = resolve51([town.n]);
    expect(shapes.map((s) => s.key)).toEqual([town.c]);
    expect(parents).toEqual([{ key: county.c, d: county.d }]);
  });

  it("같은 시군의 읍면동이 여럿이면 시군은 한 번만 넣는다", () => {
    const towns = emd51.filter((r) => r.c.startsWith(county.c)).slice(0, 2);
    expect(resolve51(towns.map((r) => r.n)).parents).toHaveLength(1);
  });

  it("시군 전체를 칠하면 옅게 칠할 시군이 없다", () => {
    expect(resolve51([county.n]).parents).toEqual([]);
    expect(resolve51([county.n, town.n]).parents).toEqual([]);
  });
});

describe("unionRegionNames", () => {
  it("여러 문자의 수신 지역을 처음 나온 순서대로 한 번씩만 모은다", () => {
    const names = unionRegionNames([
      { regionNames: ["경상남도 함안군", "경상남도 창원시"] },
      { regionNames: [] },
      { regionNames: ["경상남도 의령군", "경상남도 함안군"] },
    ]);
    expect(names).toEqual(["경상남도 함안군", "경상남도 창원시", "경상남도 의령군"]);
  });

  it("수신 지역이 있는 문자가 없으면 빈 배열이다", () => {
    expect(unionRegionNames([])).toEqual([]);
    expect(unionRegionNames([{ regionNames: [] }])).toEqual([]);
  });
});

describe("unmappedParts", () => {
  it("원문이 없으면 빠진 지역도 없다", () => {
    expect(unmappedParts("", ["경상남도 함안군"])).toEqual([]);
  });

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
