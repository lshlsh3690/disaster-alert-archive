import { useGuestFavoriteRegionsStore } from "./guestFavoriteRegionsStore";

const region = (code: string) => ({
  legalDistrictCode: code,
  regionName: `지역 ${code}`,
  createdAt: "",
});

describe("guestFavoriteRegionsStore", () => {
  beforeEach(() => {
    useGuestFavoriteRegionsStore.getState().clear();
  });

  it("예전 한도(5개)를 넘어 10개까지 추가할 수 있다", () => {
    const { add } = useGuestFavoriteRegionsStore.getState();
    for (let i = 1; i <= 10; i++) {
      expect(add(region(`11${String(i).padStart(3, "0")}00000`)).success).toBe(true);
    }
    expect(useGuestFavoriteRegionsStore.getState().regions).toHaveLength(10);
  });

  it("같은 지역 코드는 중복으로 거절한다", () => {
    const { add } = useGuestFavoriteRegionsStore.getState();
    expect(add(region("1168000000")).success).toBe(true);
    const second = add(region("1168000000"));
    expect(second.success).toBe(false);
    expect(useGuestFavoriteRegionsStore.getState().regions).toHaveLength(1);
  });
});
