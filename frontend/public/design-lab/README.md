# Frontend design study

Three isolated, responsive design proposals for 재난문자 아카이브. These are review prototypes using fictional sample messages, not a replacement for the live application. No API calls, real notification subscriptions, or authentication are involved.

## Preview

From `frontend`, run `node scripts/design-preview.mjs` and open <http://127.0.0.1:4173/design-lab/>. The dedicated server binds to loopback and serves only this directory. With the regular Next.js server, open `/design-lab/index.html` instead.

| Direction | Home | Archive | Design rationale |
| --- | --- | --- | --- |
| A 기록실 | `a.html` | `a.html?page=alerts` | Editorial hierarchy, warm paper, serif heading, restrained terracotta accent. The record itself comes first. |
| B 상황실 | `b.html` | `b.html?page=alerts` | Persistent green navigation, geographic overview, compact event stream. Designed for repeated monitoring. |
| C 생활안전 | `c.html` | `c.html?page=alerts` | Region-first daily reading, blue accent, familiar controls and an approachable tone. |

Each proposal supports region/type filters, keyword search, empty results and reset, message details, bookmarks, and a simulated mobile viewport. Bookmarks use the local storage key `design-lab-bookmarks`, shared only among these prototypes. The mobile switch embeds the same responsive page in a 390px frame; it is not a scaled screenshot.

Map paths in `map-data.js` were derived from the existing `src/components/map/koreaSido.data.ts` asset. The original map is unchanged. No new dependencies are needed. Production pages, layouts, globals, and data queries are unchanged.

## Validation

- Syntax: `node --check public/design-lab/app.js` and `node --check scripts/design-preview.mjs`.
- Browser review: all three home views at 320, 390, and 768px; no horizontal overflow.
- Interaction review: type filter, keyword search, no-results state, reset, message dialog, bookmarking, region selection, and mobile preview.
- Review screenshots are stored outside public assets in the ignored `.ui-check/design-lab/` directory.

After a direction is selected, port its typography, spacing, color tokens, and page patterns into the existing React components while retaining real queries, map interactions, translations, and authentication behavior.
