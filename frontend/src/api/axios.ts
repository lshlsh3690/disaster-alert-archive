import axios, { AxiosError, InternalAxiosRequestConfig } from "axios";
import { reissue } from "./authApi";

// 브라우저에서는 상대 경로("") + next.config.ts의 /api rewrite로 백엔드에 도달하지만,
// 서버(RSC/SSR prefetch)에는 rewrite가 적용되는 자기 자신에게 요청을 보낼 방법이 없어
// window가 없는 환경에서는 next.config.ts와 동일한 BASE_API_URL로 절대 경로를 사용한다.
const baseURL =
  typeof window === "undefined"
    ? process.env.BASE_API_URL || "https://api.disaster-alert-archive.co.kr"
    : process.env.NEXT_PUBLIC_API_URL || "";

const instance = axios.create({
  baseURL: baseURL || undefined,
  withCredentials: true,
});

// 전역 플래그 & 대기열
let isRefreshing = false;
let waitQueue: Array<{ resolve: () => void; reject: (reason: unknown) => void }> = [];

// 유틸: 재발급/로그인 요청 판별
const isReissueRequest = (config?: InternalAxiosRequestConfig) =>
  !!config?.url && config.url.includes("/api/v1/auth/reissue");

const isAuthLoginRequest = (config?: InternalAxiosRequestConfig) =>
  !!config?.url && config.url.includes("/api/v1/auth/login");

// 응답 에러 처리 (예: 401 시 refresh 등)
instance.interceptors.response.use(
  (res) => res,
  async (error: AxiosError) => {
    const original = error.config as InternalAxiosRequestConfig & {
      _retry?: boolean;
    };

    // 1) 재발급 요청 자체는 재시도 금지 (여기서 루프 끊음)
    if (isReissueRequest(original)) {
      return Promise.reject(error);
    }
    if (isAuthLoginRequest(original)) {
      // 로그인 요청은 재시도하지 않음
      return Promise.reject(error);
    }

    // 2) 이미 재시도한 요청은 더 이상 건드리지 않음
    if (original?._retry) {
      return Promise.reject(error);
    }

    // 3) 401만 재발급 시도 (단, 인증이 필요한 요청에 한함)
    if (error.response?.status === 401) {
      const authRequired = original?.headers?.["X-Auth-Required"] === "true";
      if (!authRequired) {
        // 공개 API 요청이면 재발급 시도하지 않고 그대로 실패 반환
        return Promise.reject(error);
      }
      if (isRefreshing) {
        // 이미 재발급 중이면 대기 → 완료 후 원요청 1회 재시도
        await new Promise<void>((resolve, reject) => waitQueue.push({ resolve, reject }));
        original._retry = true;
        return instance(original);
      }

      try {
        isRefreshing = true;

        // 쿠키 기반이므로 바디 불필요
        await reissue();

        // 대기중이던 요청 깨우기
        waitQueue.forEach((waiting) => waiting.resolve());
        waitQueue = [];

        // 원요청 1회만 재시도
        original._retry = true;
        return instance(original);
      } catch (e) {
        // 재발급 실패: 대기 중인 요청도 함께 실패시킨다(버리면 영원히 끝나지 않는다)
        waitQueue.forEach((waiting) => waiting.reject(e));
        waitQueue = [];
        return Promise.reject(e);
      } finally {
        isRefreshing = false;
      }
    }

    return Promise.reject(error);
  },
);

export default instance;
