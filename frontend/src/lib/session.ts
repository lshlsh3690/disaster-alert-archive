import { useAuthStore } from "@/store/authStore";

/**
 * 이 기기에 남은 로그인 상태를 지운다. 로그아웃과 탈퇴가 함께 쓴다.
 * 서버 쪽 정리(쿠키 만료, 회원 FCM 토큰 삭제)는 부르는 쪽이 먼저 끝낸다.
 */
export function clearDeviceSession() {
  useAuthStore.getState().logout();
  localStorage.removeItem("fcm-token");
}
