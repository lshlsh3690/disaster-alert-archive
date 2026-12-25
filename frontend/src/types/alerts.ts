import { z } from "zod";

export const ZRegion = z.object({
    code: z.string(),
    name: z.string(),
});

export const ZAlert = z.object({
  id: z.number(),
  sn: z.number().optional(),
  message: z.string(),
  createdAt: z.string(),
  emergencyLevelText: z.string().nullable().optional(),
  disasterType: z.string().nullable().optional(),
  originalRegion: z.string().nullable().optional(),
  regionNames: z.array(z.string()).default([]),
  legalDistrictNames: z.array(z.string()).optional(), // 상세 응답에만 있다
  eventId: z.number().nullable().optional(),
  translatedMessage: z.string().nullable().optional(),
  translatedDisasterType: z.string().nullable().optional(),
  translatedRegionNames: z.array(z.string()).nullable().optional(),
  language: z.string().nullable().optional(),
});

export type Alert = z.infer<typeof ZAlert>;

export const ZCombinedAlert = ZAlert.extend({
  source: z.enum(["OFFICIAL", "USER"]).optional(),
});
export type CombinedAlert = z.infer<typeof ZCombinedAlert>;

export const ZPageMeta = z.object({
  content: z.array(ZAlert),
  totalElements: z.number(),
  totalPages: z.number(),
  number: z.number(), // current page (0-based)
  size: z.number(),
});

export const ZPageMetaCombined = z.object({
  content: z.array(ZCombinedAlert),
  totalElements: z.number(),
  totalPages: z.number(),
  number: z.number(),
  size: z.number(),
});


export const ZRegionStat = z.object({ region: z.string(), count: z.number() });
// 법정동 코드 기준 건수(시군구 5자리 / 읍면동 8자리) — 대시보드 지도 폴리곤 코드와 직접 매칭
export const ZRegionCodeStat = z.object({ code: z.string(), count: z.number() });
export type RegionCodeStat = z.infer<typeof ZRegionCodeStat>;
export const ZRegionLevelStat = z.object({
  region: z.string(),
  total: z.number(),
  level1Count: z.number(),
  level2Count: z.number(),
  level3Count: z.number(),
});
export type RegionLevelStat = z.infer<typeof ZRegionLevelStat>;
export const ZLevelStat  = z.object({ level: z.string().nullable(), count: z.number() });
export const ZTypeStat   = z.object({ type: z.string().nullable(), count: z.number() });
export const ZDailyStat  = z.object({ date: z.string(), count: z.number() });
export type DailyStat = z.infer<typeof ZDailyStat>;

export const ZHourlyStat = z.object({ dayOfWeek: z.number(), hour: z.number(), count: z.number() });
export type HourlyStat = z.infer<typeof ZHourlyStat>;

export const ZMonthlyTypeStat = z.object({ month: z.string(), type: z.string(), count: z.number() });
export type MonthlyTypeStat = z.infer<typeof ZMonthlyTypeStat>;

export const ZStats = z.object({
  totalCount: z.number(),
  regionStats: z.array(ZRegionStat),
  levelStats: z.array(ZLevelStat),
  typeStats: z.array(ZTypeStat),
});

export type Stats = z.infer<typeof ZStats>;

export const ZLatestAlert = z.object({
  id: z.number(),
  message: z.string(),
  createdAt: z.string(),
  topRegion: z.string().optional(),     // 서버에서 대표 지역명 내려주면 사용
  disasterType: z.string().nullable().optional(),
  translatedMessage: z.string().nullable().optional(),
  translatedDisasterType: z.string().nullable().optional(),
  translatedTopRegion: z.string().nullable().optional(),
  language: z.string().nullable().optional(),
});
export type LatestAlert = z.infer<typeof ZLatestAlert>;

export const ZDashboardSummary = z.object({
  todayOfficialCount: z.number(),
  todayUserCount: z.number(),
  weekOfficialCount: z.number(), // 최근 7일(KST 오늘 포함)
  weekUserCount: z.number(),
  totalUserCount: z.number(),
  totalCombinedCount: z.number(),
});
export type DashboardSummary = z.infer<typeof ZDashboardSummary>;

export const ZWeatherTypeStat = z.object({
  date: z.string(),
  type: z.string().nullable(),
  count: z.number(),
  avgTemp: z.number().nullable(),
  minTemp: z.number().nullable(),
  maxTemp: z.number().nullable(),
  maxPrecip: z.number().nullable(),
});
export type WeatherTypeStat = z.infer<typeof ZWeatherTypeStat>;

export const ZWeatherRegionStat = z.object({
  date: z.string(),
  region: z.string(),
  count: z.number(),
  avgTemp: z.number().nullable(),
  minTemp: z.number().nullable(),
  maxTemp: z.number().nullable(),
  maxPrecip: z.number().nullable(),
});
export type WeatherRegionStat = z.infer<typeof ZWeatherRegionStat>;

export const ZWeatherCorrelationStat = z.object({
  date: z.string(),
  count: z.number(),
  avgTemp: z.number().nullable(),
  minTemp: z.number().nullable(),
  maxTemp: z.number().nullable(),
  maxPrecip: z.number().nullable(),
  avgWindSpeed: z.number().nullable(),
  primaryType: z.string().nullable(),
});
export type WeatherCorrelationStat = z.infer<typeof ZWeatherCorrelationStat>;

export const ZAlertWeatherSnapshot = z.object({
  temp: z.number().nullable(),
  precip: z.number().nullable(),
  windSpeed: z.number().nullable(),
}).nullable();
export type AlertWeatherSnapshot = z.infer<typeof ZAlertWeatherSnapshot>;