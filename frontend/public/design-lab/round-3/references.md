# Design exploration 02 — 10 directions, 20 screens

Two pages per direction: home (`overview`) and disaster-message archive/search (`?page=archive`). Screens are captured from actual browser renders at 1440 × 1000 CSS pixels. All messages, counts, dates and situations are fictional review data. These are isolated proposals, not a production redesign or live disaster report.

## User-requested reference libraries

- Designus: https://ko.designus.design/web-reference and https://ko.designus.design/reference. Reviewed the public gallery, including its descriptions of 644, Harry Atkins, Apartmentary, studio-jt, and local app examples. Used typographic hierarchy, alignment and filters as study material.
- uibowl: https://uibowl.io/website and https://uibowl.io/. Reviewed public category/pattern navigation, including business tools, maps/nearby, home, alerts, history, search, and visible calendar examples. No account or paid membership was created.
- UPA: https://upa.userspoon.com/. Corrected the abbreviated user-supplied address to this verified site. Reviewed the public search/filter structure and categorized discovery layout. No private or paid reference content was extracted.

Additional references from the first research pass: Linear's official Inbox documentation at https://linear.app/docs/inbox, Noomo's Crisis CleanUp design at https://dribbble.com/shots/18012152-Crisis-CleanUp-RealTime-Dashboard, and the public Awwwards website gallery at https://www.awwwards.com/websites/.

These are original service-specific studies inspired by patterns, not copies of third-party screens or assets. Reference-library links indicate the publicly reviewed pattern family; they do not imply a particular third-party product page was reproduced. Details for each direction are in `directions.js` and on the comparison page.

## Files

- `ui.js`: sample records, ten page compositions, filters and local-only interactions.
- `ui.css`: typography, ten visual systems, archive styles and responsive layouts.
- `shots/`: exactly twenty browser-rendered JPEG deliverables, numbered by direction and page.
- `fonts/`: locally hosted Pretendard Variable and its SIL Open Font License.
- Existing application map paths are reused from `../map-data.js`.

Run `node scripts/design-preview.mjs` from `frontend`, then open http://127.0.0.1:4173/design-lab/round-2/ . The ordinary Next.js server can serve the same files under `/design-lab/round-2/index.html`.

The live React routes, API requests, translations, authentication, and existing styling are unchanged. A selected design can subsequently be ported into the actual components.

## Verification

- Twenty screenshots rendered and visually reviewed; two different pages for each of the ten directions.
- All twenty desktop compositions checked for horizontal overflow at the capture width of 1440px.
- All ten home compositions checked for horizontal overflow at 390px.
- Shared archive keyword search, combined region filter, empty state, and filter reset exercised in the browser.
- JavaScript syntax checked with `node --check`; no new runtime dependency or application-wide build is needed for these static prototypes.
