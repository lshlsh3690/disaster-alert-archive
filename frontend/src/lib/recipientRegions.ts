// 재난문자의 수신 지역 명칭을 지도에 그릴 경계로 바꾼다. 순수 함수라 jest 로 검증한다.
import type { BBox } from "@/lib/mapViewBox";
import type { MapRegion } from "@/lib/queries/useMapRegions";

export interface SidoName {
  code: string;
  ko: string;
}

export interface RecipientShape {
  key: string;
  d: string;
  /** 확대 영역 계산용 경계 상자. 읍면동은 자체 상자가 없어 속한 시군구의 상자를 쓴다 */
  box: BBox;
  /** 위치 표시(원)의 중심을 잡을 때 쓰는 상자. 읍면동은 기준점 하나다 */
  mark: BBox;
  /** 읍면동일 때 속한 시군구 경계. 어느 시군 안인지 보이게 옅게 칠한다 */
  parent?: ParentShape;
}

export interface ParentShape {
  key: string;
  d: string;
}

// 개편 뒤에도 법정동 매핑이 옛 시도명(폐지 코드)으로 남은 문자. 하위 지명은 그대로라 시도명만 바꿔 지금 경계에서 찾는다.
const OLD_SIDO: Record<string, string> = {
  강원도: "강원특별자치도",
  전라북도: "전북특별자치도",
};

/** 예: "전라북도 전주시 완산구" → "전북특별자치도 전주시 완산구" */
function currentName(name: string): string {
  const sido = name.split(" ", 1)[0];
  return sido in OLD_SIDO ? OLD_SIDO[sido] + name.slice(sido.length) : name;
}

const shapeOfSigungu = (r: MapRegion): RecipientShape[] => (r.b ? [{ key: r.c, d: r.d, box: r.b, mark: r.b }] : []);

/**
 * 시도 전체나 시군구 경계로 풀 수 없어 읍면동 파일이 필요한 시도 코드를 모은다.
 * <p>예: ["경기도 양평군 양서면", "서울특별시"] → ["41"]
 */
export function emdSidoCodes(names: string[], sidos: SidoName[], sigungu: MapRegion[]): string[] {
  const codes = names
    .map(currentName)
    .filter((n) => !sidos.some((s) => s.ko === n) && !sigungu.some((r) => r.n === n || r.n.startsWith(`${n} `)))
    .map((n) => sidos.find((s) => n.startsWith(`${s.ko} `))?.code)
    .filter((c): c is string => c !== undefined);
  return [...new Set(codes)].sort();
}

/**
 * 지역 명칭 하나의 경계를 찾는다. 못 찾으면 빈 배열이다(상위 구역으로 넓혀 그리지 않는다).
 * <p>예: "경기도 수원시" → 수원시의 4개 구
 */
function shapesOf(name: string, sidos: SidoName[], sigungu: MapRegion[], emd: MapRegion[]): RecipientShape[] {
  // 시도 전체도 시군구 경계를 모아 그린다. 번들 시도 경계는 거칠어 확대하면 세종 같은 곳의 모양이 뭉개진다.
  const sido = sidos.find((s) => s.ko === name);
  if (sido) return sigungu.filter((r) => r.c.startsWith(sido.code)).flatMap(shapeOfSigungu);
  const exact = sigungu.find((r) => r.n === name);
  if (exact) return shapeOfSigungu(exact);
  const city = sigungu.filter((r) => r.n.startsWith(`${name} `));
  if (city.length > 0) return city.flatMap(shapeOfSigungu);
  const town = emd.find((r) => r.n === name);
  const county = town && sigungu.find((r) => r.c === town.c.slice(0, 5));
  if (!town || !county?.b) return [];
  return [{ key: town.c, d: town.d, box: county.b, mark: [...town.p, ...town.p], parent: { key: county.c, d: county.d } }];
}

// 개편으로 마지막 단어까지 바뀐 옛 이름 → 지금 이름. 통합 전 문자의 원문에만 남아 있다.
const RENAMED: Record<string, string[]> = {
  광주광역시: ["전남광주통합특별시"],
  전라남도: ["전남광주통합특별시"],
  강원도: ["강원특별자치도"],
  전라북도: ["전북특별자치도"],
  "인천광역시 중구": ["인천광역시 제물포구", "인천광역시 영종구"],
  "인천광역시 동구": ["인천광역시 제물포구"],
  "인천광역시 서구": ["인천광역시 서해구", "인천광역시 검단구"],
};

/**
 * 원문 수신 지역 중 법정동 명칭 목록에 빠진 것을 찾는다. 행정구역 통합 전 문자의 원문에는 옛 시도명이
 * 남아 있어("전라남도 무안군") 전체 이름이 아니라 마지막 단어로 견준다.
 * <p>예: ("경기도 양평군 양서면 가나리", ["경기도 양평군 양서면"]) → ["경기도 양평군 양서면 가나리"]
 */
export function unmappedParts(originalRegion: string, names: string[]): string[] {
  const lastWord = (s: string) => s.slice(s.lastIndexOf(" ") + 1);
  const mapped = new Set(names.map(lastWord));
  return originalRegion
    .split(",")
    .map((p) => p.trim().replace(/\s*전체$/, ""))
    .filter((p) => p !== "" && ![p, ...(RENAMED[p] ?? [])].some((n) => mapped.has(lastWord(n))));
}

/**
 * 여러 문자의 수신 지역을 처음 나온 순서대로 중복 없이 모은다.
 * <p>예 : [{ regionNames: ["함안군"] }, { regionNames: ["의령군", "함안군"] }] -> ["함안군", "의령군"]
 */
export function unionRegionNames(items: { regionNames: string[] }[]): string[] {
  return [...new Set(items.flatMap((item) => item.regionNames))];
}

/** 수신 지역을 그릴 경계, 읍면동이 속한 시군구 경계, 그리지 못한 지역 이름으로 나눈다. */
export function resolveRecipientRegions(input: {
  names: string[];
  originalRegion: string;
  sidos: SidoName[];
  sigungu: MapRegion[];
  emd: MapRegion[];
}): { shapes: RecipientShape[]; parents: ParentShape[]; missing: string[] } {
  const shapes = new Map<string, RecipientShape>();
  const missing = new Set(unmappedParts(input.originalRegion, input.names.map(currentName)));
  for (const name of input.names) {
    const found = shapesOf(currentName(name), input.sidos, input.sigungu, input.emd);
    if (found.length === 0) missing.add(name);
    for (const shape of found) shapes.set(shape.key, shape);
  }
  const parents = new Map<string, ParentShape>();
  for (const { parent } of shapes.values()) {
    if (parent && !shapes.has(parent.key)) parents.set(parent.key, parent);
  }
  return { shapes: [...shapes.values()], parents: [...parents.values()], missing: [...missing] };
}
