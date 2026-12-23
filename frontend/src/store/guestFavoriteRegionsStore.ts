import { create } from "zustand";
import { persist } from "zustand/middleware";
import type { MemberFavoriteRegion } from "@/types/memberFavoriteRegion";

type GuestFavoriteRegionsStore = {
  regions: MemberFavoriteRegion[];
  add: (region: MemberFavoriteRegion) => { success: boolean; message?: string };
  remove: (legalDistrictCode: string) => void;
  clear: () => void;
};

export const useGuestFavoriteRegionsStore = create<GuestFavoriteRegionsStore>()(
  persist(
    (set, get) => ({
      regions: [],
      add: (region) => {
        const { regions } = get();
        if (regions.some((r) => r.legalDistrictCode === region.legalDistrictCode)) {
          return { success: false, message: "이미 등록된 관심 지역입니다." };
        }
        set({ regions: [...regions, { ...region, createdAt: new Date().toISOString() }] });
        return { success: true };
      },
      remove: (legalDistrictCode) =>
        set((s) => ({ regions: s.regions.filter((r) => r.legalDistrictCode !== legalDistrictCode) })),
      clear: () => set({ regions: [] }),
    }),
    { name: "disaster-alert-guest-favorites" }
  )
);
