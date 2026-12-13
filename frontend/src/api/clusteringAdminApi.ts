// 클러스터링 운영 검증 관리자 API 래퍼 — 일일 구조 검사, 일일 채점(LLM 판사 건수), 평가 셋 라벨.
// DTO 필드명은 백엔드 record 와 정확히 같다.
// 서버는 ApiResponse({success, message, code, data}) 로 감싸 보내므로 안쪽 data 만 꺼내 돌려준다.
import instance from "./axios";

const BASE = "/api/v1/admin/clustering";
// 인증이 필요한 요청 표시 — axios 인터셉터는 이 헤더가 있을 때만 401 에 토큰 재발급 후 1회 재시도한다.
// 없으면 화면을 연 채 access 토큰이 만료됐을 때 기간을 바꾸면 영역에 오류만 남는다
const AUTH = { "X-Auth-Required": "true" };

/** 알림을 찾을 수 없으면 id 만 오고 나머지는 null(화면은 "원문 없음"). */
export type ClusteringAlertSummary = {
  id: number;
  sentAt: string | null;
  type: string | null;
  message: string | null;
};

/** 사람 라벨(정답). */
export type HumanLabel = "SAME" | "DIFF" | "UNSURE";

export type ClusteringDailyCheckDay = {
  date: string;
  recorded: boolean;
  incidentCount?: number;
  unassignedCount?: number;
  noEmbeddingCount?: number;
  attention?: boolean;
};

export type ClusteringDailyChecksResponse = {
  from: string;
  to: string;
  days: ClusteringDailyCheckDay[];
};

/** 날짜별 구조 검사(미배정·임베딩 없음). */
export async function fetchClusteringDailyChecks(from: string, to: string): Promise<ClusteringDailyChecksResponse> {
  const res = await instance.get(`${BASE}/daily-checks`, { params: { from, to }, headers: AUTH });
  return res.data.data as ClusteringDailyChecksResponse;
}

/** 구조 검사에서 문제가 된 사건 알림 하나(미배정 또는 임베딩 없음). 미배정이면 eventId·mergeMethod 가 null. */
export type ClusteringDailyCheckAlert = {
  id: number;
  sentAt: string;
  type: string | null;
  message: string | null;
  unassigned: boolean;
  noEmbedding: boolean;
  eventId: number | null;
  mergeMethod: string | null;
};

export type ClusteringDailyCheckAlertsResponse = {
  date: string;
  alerts: ClusteringDailyCheckAlert[];
};

/** 그날의 문제 사건 알림(발송 시각 순). 숫자는 검사 당시 값이고 이 목록은 지금 조회한 값이다. */
export async function fetchClusteringDailyCheckAlerts(date: string): Promise<ClusteringDailyCheckAlertsResponse> {
  const res = await instance.get(`${BASE}/daily-checks/${date}/alerts`, { headers: AUTH });
  return res.data.data as ClusteringDailyCheckAlertsResponse;
}

// ---- 일일 채점 — LLM 판사가 판정한 쌍의 건수만 받는다(점수·비율 없음) ----

/** 일일 채점 날짜의 상태. NO_RECORD 는 날짜와 상태만 온다. */
export type ClusteringDailyScoreStatus = "SCORED" | "NO_RECORD";

/** 그날 채점한 판사. 판사 버전 목록에 없는 버전이면 model 이 없다. */
export type ClusteringDailyScoreJudge = { version: string; model?: string | null };

/**
 * 기록 없는 날은 날짜·상태 외의 키가 생략된다.
 * candidatePairCount 는 그날 후보로 잡힌 쌍의 총수로, pairCount 보다 크면 판정한 쌍은 그중 무작위 표본이다(옛 기록은 없거나 null).
 */
export type ClusteringDailyScoreDay = {
  date: string;
  status: ClusteringDailyScoreStatus;
  incidentCount?: number;
  pairCount?: number;
  candidatePairCount?: number | null;
  correctlyMerged?: number;
  overMerged?: number;
  missed?: number;
  unsureCount?: number;
  formatFailureCount?: number;
  judge?: ClusteringDailyScoreJudge;
};

export type ClusteringDailyScoresResponse = {
  from: string;
  to: string;
  days: ClusteringDailyScoreDay[];
};

/** 날짜별 일일 채점(최신 날짜 먼저). */
export async function fetchClusteringDailyScores(from: string, to: string): Promise<ClusteringDailyScoresResponse> {
  const res = await instance.get(`${BASE}/daily-scores`, { params: { from, to }, headers: AUTH });
  return res.data.data as ClusteringDailyScoresResponse;
}

/** 불일치 쌍 종류. 과병합 = OVER_MERGED, 과소병합 = MISSED. */
export type DisagreementKind = "OVER_MERGED" | "MISSED";

/** 불일치 쌍의 판사 판정. 과병합은 판사 DIFF, 과소병합은 판사 SAME 일 때만 생긴다. */
export type JudgeVerdict = "SAME" | "DIFF";

/** 채점한 쌍의 알림 하나. regionNames 는 수신 지역 이름들. */
export type ClusteringDailyScoreAlert = {
  id: number;
  sentAt: string | null;
  disasterType: string | null;
  regionNames: string[];
  body: string | null;
};

/** eventA/eventB 는 시스템이 배정한 이벤트 id(미배정이면 null). */
export type ClusteringDailyScoreDisagreement = {
  kind: DisagreementKind;
  judgeVerdict: JudgeVerdict;
  eventA: number | null;
  eventB: number | null;
  alertA: ClusteringDailyScoreAlert;
  alertB: ClusteringDailyScoreAlert;
};

export type ClusteringDailyScoreDisagreementsResponse = {
  date: string;
  pairs: ClusteringDailyScoreDisagreement[];
};

/** 그날의 과병합·과소병합 쌍. */
export async function fetchClusteringDailyScoreDisagreements(date: string): Promise<ClusteringDailyScoreDisagreementsResponse> {
  const res = await instance.get(`${BASE}/daily-scores/${date}/disagreements`, { headers: AUTH });
  return res.data.data as ClusteringDailyScoreDisagreementsResponse;
}

// ---- 평가 셋 라벨(evaluation_pair_label) — 클러스터링 평가의 정답을 관리자 화면에서 보고 고친다 ----

/** 두 알림의 지역 관계. 옛 행에는 없어 null 일 수 있다. */
export type EvalLabelRelation = "SAME_SIGUNGU" | "ADJACENT_SIGUNGU";

/** 평가 셋 하나의 요약. lastUpdatedAt 은 라벨을 고친 적 없으면 null. */
export type EvalLabelDataset = {
  name: string;
  pairs: number;
  same: number;
  diff: number;
  unsure: number;
  lastUpdatedAt: string | null;
};

export type EvalLabelDatasetsResponse = { datasets: EvalLabelDataset[] };

/** 라벨 쌍 하나. criteriaDate 는 라벨을 매긴(마지막으로 고친) 때의 판정 기준 시점, updatedAt 은 고친 적 없으면 null. */
export type EvalLabelPair = {
  id: number;
  relation: EvalLabelRelation | null;
  label: HumanLabel;
  criteriaDate: string | null;
  updatedAt: string | null;
  alertA: ClusteringAlertSummary;
  alertB: ClusteringAlertSummary;
};

/** labelCounts 는 label 필터와 상관없이 그 셋 전체 기준. */
export type EvalLabelsResponse = {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  labelCounts: { same: number; diff: number; unsure: number };
  pairs: EvalLabelPair[];
};

export type EvalLabelsParams = { dataset: string; label?: HumanLabel | null; page?: number; size?: number };

/** 사유는 필수(공백만이면 서버가 400). 기준 시점·수정자는 서버가 붙인다. */
export type UpdateEvalLabelRequest = { label: HumanLabel; reason: string };

export type EvalLabelResponse = { id: number; label: HumanLabel; criteriaDate: string | null; updatedAt: string | null };

/** 변경 한 번. changedBy 는 바꾼 관리자의 회원 id. */
export type EvalLabelChange = { oldLabel: HumanLabel; newLabel: HumanLabel; reason: string; changedBy: number; changedAt: string };

export type EvalLabelHistoryResponse = { labelId: number; changes: EvalLabelChange[] };

/** 평가 셋 목록(이름순). */
export async function fetchEvalLabelDatasets(): Promise<EvalLabelDatasetsResponse> {
  const res = await instance.get(`${BASE}/eval-labels/datasets`, { headers: AUTH });
  return res.data.data as EvalLabelDatasetsResponse;
}

/** 평가 셋 하나의 라벨 목록(넣은 순서). label 이 없으면 파라미터를 빼서 모든 라벨을 받는다. */
export async function fetchEvalLabels(params: EvalLabelsParams): Promise<EvalLabelsResponse> {
  const { dataset, label, page = 0, size = 20 } = params;
  const res = await instance.get(`${BASE}/eval-labels`, {
    params: { dataset, page, size, ...(label ? { label } : {}) },
    headers: AUTH,
  });
  return res.data.data as EvalLabelsResponse;
}

/** 라벨을 고친다. 같은 라벨이면 서버가 아무것도 바꾸지 않고 현재 값을 돌려준다. */
export async function updateEvalLabel(id: number, body: UpdateEvalLabelRequest): Promise<EvalLabelResponse> {
  const res = await instance.put(`${BASE}/eval-labels/${id}`, body, { headers: AUTH });
  return res.data.data as EvalLabelResponse;
}

/** 라벨 하나의 변경 이력(최신 먼저). */
export async function fetchEvalLabelHistory(id: number): Promise<EvalLabelHistoryResponse> {
  const res = await instance.get(`${BASE}/eval-labels/${id}/history`, { headers: AUTH });
  return res.data.data as EvalLabelHistoryResponse;
}
