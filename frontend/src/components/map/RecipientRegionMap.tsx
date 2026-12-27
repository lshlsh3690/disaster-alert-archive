"use client";

// 재난문자 상세와 사건 상세의 수신 지역 카드. 지도는 대시보드 지도(KoreaMap25D)를 수신 지역 표시 모드로 쓴다.
import { useMemo } from "react";
import { useTranslation } from "react-i18next";
import KoreaMap25D from "./KoreaMap25D";
import { KOREA_SIDO } from "./koreaSido.data";
import { useEmdRegionsOf, useSigunguRegions } from "@/lib/queries/useMapRegions";
import { BASE_VIEWBOX, fitViewBox, unionBBox } from "@/lib/mapViewBox";
import { emdSidoCodes, resolveRecipientRegions } from "@/lib/recipientRegions";

/** 확대 지도가 전국 지도의 이 비율보다 좁을 때만 따로 보여 준다 */
const ZOOM_WORTH = 0.6;
/** 수신 지역 전체가 이 크기(viewBox 단위)보다 작으면 전국 지도에서 안 보여 원을 둘러 준다 */
const RING_BELOW = 30;

interface Props {
  names: string[];
  /** 문자 원문의 수신 지역. 여러 문자를 합친 사건에는 없다 */
  originalRegion?: string;
  /** 제목 아래 안내 문구. 없으면 재난문자용 문구를 쓴다 */
  note?: string;
}

export default function RecipientRegionMap({ names, originalRegion = "", note }: Props) {
  const { t } = useTranslation();
  const sigunguQuery = useSigunguRegions(true);
  const sigungu = sigunguQuery.data;
  const emdQuery = useEmdRegionsOf(sigungu ? emdSidoCodes(names, KOREA_SIDO, sigungu) : []);

  const resolved = useMemo(
    () =>
      sigungu && !emdQuery.isPending
        ? resolveRecipientRegions({ names, originalRegion, sidos: KOREA_SIDO, sigungu, emd: emdQuery.data })
        : null,
    [names, originalRegion, sigungu, emdQuery.isPending, emdQuery.data]
  );

  const box = resolved && unionBBox(resolved.shapes.map((s) => s.box));
  const showZoom = !!box && fitViewBox(box).w < BASE_VIEWBOX.w * ZOOM_WORTH;
  const mark = resolved && unionBBox(resolved.shapes.map((s) => s.mark));
  const ring: [number, number] | null =
    mark && mark[2] - mark[0] < RING_BELOW && mark[3] - mark[1] < RING_BELOW
      ? [(mark[0] + mark[2]) / 2, (mark[1] + mark[3]) / 2]
      : null;

  return (
    <section className="space-y-3 rounded-[var(--radius-panel-card)] border border-[var(--line)] bg-[var(--surface)] p-5 shadow-[0_10px_30px_rgba(28,39,60,0.04)]">
      <div>
        <h2 className="text-lg font-semibold text-[var(--ink)]">{t("alertDetail.recipientTitle")}</h2>
        <p className="text-[13px] text-[var(--text-muted)]">{note ?? t("alertDetail.recipientNote")}</p>
      </div>

      {(sigunguQuery.isError || emdQuery.isError) && (
        <p role="alert" className="text-[13px] text-[var(--coral)]">{t("dashboard.mapLoadError")}</p>
      )}
      {!resolved && !sigunguQuery.isError && <p className="text-[13px] text-[var(--text-muted)]">{t("dashboard.mapLoading")}</p>}

      {resolved && resolved.shapes.length > 0 && (
        <div className={`grid gap-4 ${showZoom ? "sm:grid-cols-2" : ""}`}>
          <figure className="mx-auto w-full max-w-sm">
            <KoreaMap25D height="360px" recipient={{ shapes: resolved.shapes, parents: resolved.parents, ring, ariaLabel: t("alertDetail.recipientNationwide") }} />
            <figcaption className="text-center text-xs text-[var(--text-subtle)]">{t("alertDetail.recipientNationwide")}</figcaption>
          </figure>
          {showZoom && box && (
            <figure className="mx-auto w-full max-w-sm">
              <div className="overflow-hidden rounded-[var(--radius-control)] border border-[var(--line)]">
                <KoreaMap25D height="360px" recipient={{ shapes: resolved.shapes, parents: resolved.parents, zoom: box, ariaLabel: t("alertDetail.recipientZoom") }} />
              </div>
              <figcaption className="text-center text-xs text-[var(--text-subtle)]">{t("alertDetail.recipientZoom")}</figcaption>
            </figure>
          )}
        </div>
      )}

      {resolved && resolved.missing.length > 0 && (
        <p role="note" className="rounded-[var(--radius-control)] bg-[var(--canvas)] px-3 py-2 text-[13px] text-[var(--text-body)]">
          {t("alertDetail.recipientMissing", { names: resolved.missing.join(", ") })}
        </p>
      )}
    </section>
  );
}
