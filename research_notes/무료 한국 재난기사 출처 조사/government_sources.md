# Free Korean government / public-sector sources of disaster news and press releases (checked 2026-11-29)

Labels used below: **[LIVE]** = I sent the request or read the official page myself on 2026-11-29 (keyless, no account). **[SEARCH]** = taken from a web-search summary only, not opened or verified.

## Which sources offer a working machine-readable feed or API for disaster news today?

### Takeaway
The only free sources of actual disaster *news* (not government PR) are two government re-distributions of Yonhap (연합뉴스): a keyless JSON/HTML endpoint on 국민재난안전포털 (safekorea) and a key-based API on 재난안전데이터공유플랫폼 (safetydata). For government press releases, korea.kr RSS was shut down on 2026-07-01, while the 행안부 RSS feed, korea.kr keyword search pages and a data.go.kr policy-news API still work.

### Cited Findings

#### Summary table

| Source | Content | Machine-readable? | Key needed | Keyless result seen [LIVE] | Link to article? |
|---|---|---|---|---|---|
| safekorea 재난안전뉴스 | Yonhap news | JSON (latest few) + HTML list/search | No | 200 | Yes (portal view page) |
| safetydata 연합뉴스_데이터 | Yonhap news | REST JSON | Yes (signup + application) | 200 body `resultCode 30` | **No URL field** |
| korea.kr RSS | Ministry releases | Discontinued | - | guessed feed URLs 404 | - |
| korea.kr 보도자료 search | Ministry releases | HTML only | No | 200 | Yes |
| data.go.kr 정책뉴스 API | Policy news | REST XML | Yes (auto-approval) | 401 SERVICE_KEY_IS_NULL | Yes (OriginalUrl) |
| 행안부 RSS | MOIS releases | RSS 2.0 | No | 200 XML | Yes |
| 산림청 press board | Forest Service releases | HTML only | No | 200 | Yes |
| 소방청 own site | NFA releases | Crawl blocked by robots | - | robots only | - |
| KBS 재난포털 | KBS news/CCTV | No public API found | - | 200 HTML | Reuse forbidden by footer |
| Local gov APIs on data.go.kr | Si/gun/gu or province releases | REST / LINK | Yes | not called | varies |

#### 국민재난안전포털 safekorea (국민안전24)
- [LIVE] `https://www.safekorea.go.kr/safekorea-kor/main/mainCalamitySafetyNews.do` answers a keyless GET with HTTP 200 `application/json` (6,888 bytes). Fields: `rnum, cno, ctitle, cwriter, cteamname, cdate, ccontent`. All 5 items were dated 2026-11-29 and the sample writer was 연합뉴스. — [endpoint](https://www.safekorea.go.kr/safekorea-kor/main/mainCalamitySafetyNews.do)
- [LIVE] List/search page `.../ctim/cnews/calamitySafetyNews.do?menuSn=35` returns 200; the same URL accepts a POST with `keyword`, `startDate`, `endDate`, `currentPage`. A keyless test (`keyword=화재`, 2026-11-01 to 11-29) returned 200, 10 items per page, matching titles, pagination up to page 17. — [news list](https://www.safekorea.go.kr/safekorea-kor/ctim/cnews/calamitySafetyNews.do?menuSn=35)
- [LIVE] Sample search hits include local incidents: "휴일 아침 서울 대치동 아파트 화재…", "인천 영흥도 야산 화재…", "강원 주말 곳곳서 교통사고·화재 잇따라…고성서 50대 중상". — [news list](https://www.safekorea.go.kr/safekorea-kor/ctim/cnews/calamitySafetyNews.do?menuSn=35)
- [LIVE] Per-article page `.../ctim/cnews/calamitySafetyNewsView.do?menuSn=35&cno=23650` opens with a keyless GET (200) and shows title, 작성자 연합뉴스 and the full article. — [view page](https://www.safekorea.go.kr/safekorea-kor/ctim/cnews/calamitySafetyNewsView.do?menuSn=35&cno=23650)
- [LIVE] `/robots.txt` is not a real robots file: it returns the portal's HTML page (200, redirecting to `/safekorea-kor/main/main.do`). — [robots URL](https://www.safekorea.go.kr/robots.txt)

#### 재난안전데이터공유플랫폼 safetydata.go.kr
- [LIVE] Dataset `연합뉴스_데이터` (dataSn=46). The page's metadata JSON gives rootInstNm `연합뉴스`, tkcgDeptTelno `02-398-3556`, updtIntvCn `5분`, interface `DSSP-IF-00051`, data-update timestamp falling on 2026-11-29, type shown as `민간`. — [dataset page](https://www.safetydata.go.kr/disaster-data/view?dataSn=46)
- [LIVE] Endpoint: `https://www.safetydata.go.kr/V2/api/DSSP-IF-00051?serviceKey=...&pageNo=&numOfRows=`. Request parameters: `serviceKey` (required), `numOfRows`, `pageNo`, `returnType`, `inqDt`. Response fields: `YNA_NO, YNA_TTL, YNA_CN (6000), YNA_YMD, YNA_WRTR_NM, CRT_DT`. **There is no URL field, no region field and no keyword parameter.** — [dataset page](https://www.safetydata.go.kr/disaster-data/view?dataSn=46)
- [LIVE] Keyless call returns HTTP 200 with `{"resultCode":"30","errorMsg":"등록되지 않은 서비스키"}`. — [API](https://www.safetydata.go.kr/V2/api/DSSP-IF-00051)
- [LIVE] The public preview returns 100 sample rows (dated January 2024 in the ones inspected) with local items such as 곡성, 횡성, 아산, 대전 서구, 단양 accidents and fires. `YNA_NO` is a 6-digit number (e.g. 737476); article text ends with "yna.co.kr(끝)" but no article link was present. — [dataset page](https://www.safetydata.go.kr/disaster-data/view?dataSn=46)
- [LIVE] "오픈API를 활용하기 위해서는 공유플랫폼 회원 가입 및 활용 신청이 필요". — [dataset page](https://www.safetydata.go.kr/disaster-data/view?dataSn=46)
- [LIVE] Same dataset is listed on data.go.kr as `행정안전부_공유플랫폼_연합뉴스_데이터` (LINK type): 비용 무료, 개발단계 자동승인, 운영단계 심의승인, traffic "해당 기관의 정책에 따라 트래픽 수는 상이 할 수 있음". — [data.go.kr 15139752](https://www.data.go.kr/data/15139752/openapi.do)
- [LIVE] The older `연합뉴스` service was retired in favour of `연합뉴스_데이터` (notice posted 2025-04-17). — [notice](https://www.safetydata.go.kr/notice/selectNotice?tbbsSn=1799&bbsSn=28)
- [LIVE] robots.txt: `User-agent: * / Allow: /`. — [robots](https://www.safetydata.go.kr/robots.txt)
- [SEARCH] A personal blog reports a 100 calls/day quota for an API on this platform (not confirmed for this dataset). — [velog](https://velog.io/@gyu_p/%EC%9E%AC%EB%82%9C%EC%95%88%EC%A0%84%ED%94%8C%EB%9E%AB%ED%8F%BC)

#### 대한민국 정책브리핑 korea.kr
- [LIVE] Official notice (등록일 2026.07.01): "정책브리핑 RSS 서비스가 아래와 같이 제공 중단됩니다. ㅇ 중단일시: 2026. 7. 1.(수) ㅇ 중단대상: 정책브리핑 RSS 서비스 ㅇ 중단사유: 콘텐츠 저작권 등 권리 보호에 따른 제공방식 변경". — [notice](https://www.korea.kr/etc/noticeView.do?newsId=132038885)
- [LIVE] `/rss/pressrelease.xml` and `/rss/dept_mois.xml` returned 404; `/etc/rss.do` redirected to the main page. — [korea.kr](https://www.korea.kr/etc/rss.do)
- [LIVE] robots.txt: `User-Agent: * Allow: /` (only Googlebot is disallowed from `/totalSearch.do`). — [robots](https://www.korea.kr/robots.txt)
- [LIVE] Keyless GET keyword + date search works on the press-release list: `https://www.korea.kr/briefing/pressReleaseList.do?pageIndex=1&srchWord=<UTF-8>&period=direct&startDate=YYYY-MM-DD&endDate=YYYY-MM-DD&srchStartDate=...&srchEndDate=...`. 산불, 11-01 to 11-29: 103 results; 화재, same range: 60; 산불, 04-01 to 04-07: 32 (so the date filter applies). Results show title, snippet, date, ministry; links are `pressReleaseView.do?newsId=N`. — [press list](https://www.korea.kr/briefing/pressReleaseList.do)
- [LIVE] 산림청 regional-office releases appear there (e.g. 서부지방산림청 함양국유림관리소, 거제·통영, 2026-04-07). — [press list](https://www.korea.kr/briefing/pressReleaseList.do)

#### data.go.kr 정책브리핑 정책뉴스 API
- [LIVE] `문화체육관광부_정책브리핑_정책뉴스_API`: `https://apis.data.go.kr/1371000/policyNewsService2/policyNewsList2`; parameters `serviceKey`, `startDate`, `endDate` (all required; no keyword or region). Response includes `Title, ApproveDate, MinisterCode, OriginalUrl, KoglType, GroupingCode` (description: "brief : 보도자료"), `DataContents`. 무료, 개발·운영 자동승인, 개발계정 1,000 calls, 수정일 2026-11-10. — [data.go.kr 15095335](https://www.data.go.kr/data/15095335/openapi.do)
- [LIVE] Keyless call: HTTP 401 `SERVICE_KEY_IS_NULL`. — [API](https://apis.data.go.kr/1371000/policyNewsService2/policyNewsList2?startDate=20261128&endDate=20261129)
- [LIVE] `https://apis.data.go.kr/1371000/pressReleaseService/pressReleaseList` returns HTTP 400 `NO_OPENAPI_SERVICE_ERROR` ("해당 오픈API 서비스가 없거나 폐기됨"); the dataset page id 15095295 is 404. The URL and id were my recollection, not taken from a current official page. — [API](https://apis.data.go.kr/1371000/pressReleaseService/pressReleaseList)

#### 행정안전부 (mois.go.kr)
- [LIVE] `https://www.mois.go.kr/gpms/view/jsp/rss/rss.jsp?ctxCd=1012` returns 200 `text/xml`, 3.2 MB, channel title 보도자료, 34 items, newest 2026-11-29, oldest in feed 2026-11-23. Items have title, link (`commonSelectBoardArticle.do?bbsId=BBSMSTR_000000000008&nttId=...`), pubDate and full HTML body. First item was an urgent instruction about a vessel collision off 인천 옹진군. — [RSS](https://www.mois.go.kr/gpms/view/jsp/rss/rss.jsp?ctxCd=1012)
- [LIVE] robots.txt: `User-agent: * Allow: /`. — [robots](https://www.mois.go.kr/robots.txt)

#### 산림청 (forest.go.kr)
- [LIVE] Press board keyword search works keyless: `https://www.forest.go.kr/kfsweb/cop/bbs/selectBoardList.do?bbsId=BBSMSTR_1036&mn=NKFS_04_02_01&searchtitle=title&searchWrd=<kw>&ntcStartDt=YYYY-MM-DD&ntcEndDt=YYYY-MM-DD` (산불, November: 200, "총게시글 : 46 건"). — [board](https://www.forest.go.kr/kfsweb/cop/bbs/selectBoardList.do?bbsId=BBSMSTR_1036&mn=NKFS_04_02_01)
- [LIVE] robots.txt allows `/` for general agents, disallows `/kfsweb/kfs/search.do`, and blocks Amazon bots entirely. — [robots](https://www.forest.go.kr/robots.txt)
- [LIVE] No RSS link was found on the main page (the `BBRSS_*` hits are board ids, not feeds). — [main](https://www.forest.go.kr/kfsweb/kfs/idx/Index.do)

#### 소방청 (nfa.go.kr)
- [LIVE] robots.txt for `*` disallows `/nfa/news/`, `/nfa/pressrelease/`, `/nfa/communication/`, `/nfa/publicrelations/`, `/*boardId=`, `/board/`, `/search/totalSearch.do`. — [robots](https://www.nfa.go.kr/robots.txt)

#### 기상청
- [LIVE] robots.txt (kma.go.kr and weather.go.kr) allows `/` but disallows `/kma/sch` (site search). — [robots](https://www.kma.go.kr/robots.txt)
- [SEARCH] KMA's RSS service is a weather-data feed, not a news feed. — [weather.go.kr RSS](https://www.weather.go.kr/plus/rss.jsp)

#### KBS 재난포털 (d.kbs.co.kr)
- [LIVE] Home returns 200 (4.2 MB HTML); I saw no RSS or public API link (only internal ajax and CCTV stream URLs). Footer: "© KBS. All rights reserved. 무단 전재, 재배포 및 이용(AI 학습 포함) 금지". robots.txt allows `/`, disallows `/broadcast/*`. — [d.kbs.co.kr](https://d.kbs.co.kr/), [robots](https://d.kbs.co.kr/robots.txt)

#### Local-government press release APIs
- [LIVE] data.go.kr API search for "보도자료" lists, among others: 경상남도, 경기도 파주시, 경기도 과천시, 대구광역시 동구, 서울 광진구, 서울 성북구, 제주 서귀포시, 경기도_보도자료 현황, 문화체육관광부_15개 기관 보도자료. — [data.go.kr search](https://www.data.go.kr/tcs/dss/selectDataSetList.do?dType=API&keyword=%EB%B3%B4%EB%8F%84%EC%9E%90%EB%A3%8C&perPage=60)
- [LIVE] 경남: `https://apis.data.go.kr/6480000/getgsndnews`; params as parsed `numOfRows, pageNo, resultType`; 10,000/day dev; 이용허락범위 제한 없음. — [15062546](https://www.data.go.kr/data/15062546/openapi.do)
- [LIVE] 파주: `https://apis.data.go.kr/4060000/pressrelease`; params `bgngYmd, endYmd, year, numOfRows, pageNo` (date range, no keyword); 1,000/day dev; 제한 없음. — [15159546](https://www.data.go.kr/data/15159546/openapi.do)
- [LIVE] 대구 동구: `https://apis.data.go.kr/3420000/dongguOfficePressReleaseService`; paging params only; 10,000/day dev; 제한 없음. — [15110424](https://www.data.go.kr/data/15110424/openapi.do)
- [LIVE] 광진구, 성북구, 경기도_보도자료 현황, 문체부 15개 기관 are `LINK` type (hosted elsewhere). — [15063658](https://www.data.go.kr/data/15063658/openapi.do)
- [LIVE] data.go.kr API searches for "산림청 보도자료", "소방청 보도자료", "기상청 보도자료" returned no API entries. — [data.go.kr](https://www.data.go.kr/tcs/dss/selectDataSetList.do?dType=API)
- [LIVE] 경기도뉴스포털 API: "도정소식 콘텐츠를 31개 시군을 대상으로만 활용되도록 공개한" (not for outside developers); it has a `keyword` parameter and 시군별 keys. — [guide](https://gnews.gg.go.kr/rss/gnews_guide.do)
- [SEARCH] 서울 열린데이터광장 has a 서울시 보도자료 dataset (daily, 공공누리 4유형); whether it has an OpenAPI was not established. — [data.seoul.go.kr](https://data.seoul.go.kr/dataList/OA-22195/S/1/datasetView.do)

### Inferences
- Best fit for "up to 5 related news items per event" among government sources is safekorea: it is real news, searchable by keyword and date, keyless and linkable. Risks: the endpoints are undocumented internals of the web UI, there is no stated permission for automated use, and they can change without notice.
- safetydata is the only *documented* news API, but without a URL field you cannot meet "title + link". `YNA_NO` (about 737,000) and safekorea `cno` (about 23,650) are different number spaces, so one cannot be mapped to the other by id. It could still be matched by title against another link source, which adds complexity.
- safekorea volume looks like a curated subset of Yonhap: cno values suggest roughly a few tens of items per day. Expect good coverage of notable fires, crashes and weather events, patchy coverage of very small local incidents. This was not measured.
- Government press releases cover large events well (national response, 산불) and very local building fires or road collapses poorly. Local-government APIs would need one integration per municipality and cover only a handful of areas.
- 소방청's own press pages should not be crawled; its releases may be reachable through korea.kr instead.

### Gaps
- No call was made with a key, so actual response samples, history depth, `inqDt` format/semantics and real quotas for safetydata and the policy-news API are unverified.
- Whether the policy-news API includes ministry press releases (GroupingCode mentions `brief`) and whether it limits the date window (the spec example spans 3 days) is unverified.
- Whether safekorea's 재난안전뉴스 is still linked from the current navigation, and its long-term status after the 국민안전24 rebranding, is unknown.
- 행안부 RSS URL was found by trying a known URL pattern, not from an official RSS guide page. 산림청 and 소방청 RSS guide pages were not found (not exhaustively searched).
- Seoul and Gyeonggi 데이터 portals were not probed directly; many si/gun/gu RSS feeds that may exist were not surveyed.

## Which sources allow storing and publicly displaying title + link (official wording)?

### Takeaway
Government-authored releases marked 공공누리 제1유형 are clearly reusable with attribution (korea.kr, 행안부, policy-news API). For the Yonhap content no official text clearly grants title+link redistribution: safetydata states 공공누리 type 3/4 (type 4 = non-commercial, no modification) while data.go.kr says "제한 없음", and I found no terms at all for safekorea's news pages.

### Cited Findings
- korea.kr 저작권정책 [LIVE]: "정책브리핑에서 제공하는 모든 자료는 ... 원칙적으로 문화체육관광부에 저작권이 있으며, 저작권법 제24조의2 (공공저작물의 자유이용)에 따라 별도의 이용 허락 없이 자유이용이 가능합니다." — [copyright policy](https://www.korea.kr/guide/copyRight.do)
- Same page: "자유이용이 가능한 자료는 '... (공공누리, KOGL) 제1유형'을 부착하여 개방하고 있으므로 공공누리 표시가 부착된 저작물인지를 확인한 이후에 텍스트는 자유롭게 이용하시기 바랍니다. 자유이용의 경우, 이용자께서는 반드시 저작물의 출처를 구체적으로 표시 하여야 합니다." — [copyright policy](https://www.korea.kr/guide/copyRight.do)
- Same page, link and photo conditions: "다른 인터넷 사이트에 정책브리핑의 저작물을 직접 링크하는 경우 무분별한 자유이용을 방지하기 위하여 본 저작권 정책도 함께링크하여 주시기 바랍니다." Photos and images need prior consultation; photos belong to agencies and 연합뉴스. Releases in 브리핑룸 flow in automatically from each ministry. — [copyright policy](https://www.korea.kr/guide/copyRight.do)
- 행안부 [LIVE]: "행정안전부가 저작재산권의 전부를 보유한 저작물의 경우에는 ... 별도의 이용허락 없이 자유이용이 가능합니다. 단, ... 공공누리 ... 제1유형을 부착하여 개방하고 있으므로 공공누리 표시가 부착된 저작물인지를 확인한 이후에 자유롭게 이용" and "반드시 저작물의 출처를 구체적으로 표시". — [MOIS copyright](https://www.mois.go.kr/frt/sub/a08/copyrightPolicy/screen.do)
- 산림청 [LIVE]: works it fully owns (or has consent for) are opened with a 공공누리 mark and "별도의 이용허락 없이 자유이용이 가능"; the page explains types 1 to 4, so the mark on each item matters. — [KFS copyright](https://www.forest.go.kr/kfsweb/kfi/kfs/cms/cmsView.do?mn=NKFS_07_07&cmsId=FC_000367)
- Policy-news API [LIVE]: 이용허락범위 "공공저작물 : 출처표시 (제 1유형)", 비용 무료. — [data.go.kr 15095335](https://www.data.go.kr/data/15095335/openapi.do)
- safetydata, shown on the 연합뉴스_데이터 page [LIVE]: "이용허락범위는 데이터 제공기관이 공공기관인 경우, 공공누리의 제3유형에 해당하며, 민간기관 또는 유관기관인 경우에는 공공누리의 제4유형에 해당합니다." — [dataset page](https://www.safetydata.go.kr/disaster-data/view?dataSn=46)
- Conflicting statement [LIVE]: data.go.kr lists the same Yonhap dataset as "이용허락범위 제한 없음". — [data.go.kr 15139752](https://www.data.go.kr/data/15139752/openapi.do)
- 공공누리 type definitions [LIVE]: type 1 = 출처표시, commercial and non-commercial use, derivatives allowed; type 3 = 출처표시 + 변경금지; type 4 = 출처표시 + 상업적 이용금지 + 변경금지 ("비영리 목적으로만 이용 가능"). — [KOGL](https://www.kogl.or.kr/info/license.do)
- KBS [LIVE]: "무단 전재, 재배포 및 이용(AI 학습 포함) 금지". — [d.kbs.co.kr](https://d.kbs.co.kr/)
- safekorea [LIVE]: the news view page's footer showed a privacy-policy link but I found no copyright policy or terms link in its HTML. — [view page](https://www.safekorea.go.kr/safekorea-kor/ctim/cnews/calamitySafetyNewsView.do?menuSn=35&cno=23650)
- Local APIs (경남, 파주, 대구 동구) [LIVE]: "이용허락범위 제한 없음". — [15062546](https://www.data.go.kr/data/15062546/openapi.do), [15159546](https://www.data.go.kr/data/15159546/openapi.do), [15110424](https://www.data.go.kr/data/15110424/openapi.do)

### Inferences
- Yonhap is a private company (the platform tags the dataset 민간), so the platform's own rule points to type 4: attribution, non-commercial, unmodified titles. A non-commercial personal site fits, but adding ads would likely break it. Show titles unaltered with "연합뉴스" and the date, and do not republish body text. Confirm with the platform (재난안전데이터과 044-205-4467) because of the "제한 없음" conflict.
- safekorea displaying Yonhap text does not transfer rights to third parties. Linking to the portal's view page and storing title/date is low-risk in practice but is not backed by any explicit license I found.
- korea.kr ending RSS for "저작권 등 권리 보호" signals reluctance about automated redistribution even though the 저작권정책 still allows KOGL-1 text. Check each item's KOGL mark and add the copyright-policy link next to korea.kr links.
- "Title + link" is not addressed explicitly by any of these policies; the conclusions above are my reading, not legal advice.

### Gaps
- safetydata's site-wide terms of use and the terms shown at API application time (behind login) were not read; they may add redistribution limits.
- No Yonhap-specific condition for the platform data was found. Yonhap's own copyright page was not checked (outside government sources).
- Per-item KOGL marks on 행안부, 산림청 and korea.kr releases were not sampled.

## Can they be searched by region name and date?

### Takeaway
No source has a structured region filter for news; region matching must be done by keyword or by filtering text yourself. safekorea, korea.kr and 산림청 support keyword + date range; the documented APIs support date only or paging only.

### Cited Findings

| Source | Keyword | Date range | Region filter | Basis |
|---|---|---|---|---|
| safekorea news search | `keyword` (전체/제목/내용 selector on page) | `startDate`/`endDate`, UI caps the window at 1 month, default last 7 days | none (keyword only) | [LIVE](https://www.safekorea.go.kr/safekorea-kor/ctim/cnews/calamitySafetyNews.do?menuSn=35) |
| safetydata Yonhap API | none | only `inqDt` | none | [LIVE](https://www.safetydata.go.kr/disaster-data/view?dataSn=46) |
| korea.kr press search | `srchWord` | `startDate`/`endDate` | none (ministry filter `repCode`) | [LIVE](https://www.korea.kr/briefing/pressReleaseList.do) |
| 정책뉴스 API | none | `startDate`/`endDate` (required) | none | [LIVE](https://www.data.go.kr/data/15095335/openapi.do) |
| 행안부 RSS | none | none (about last 7 days in the feed) | none | [LIVE](https://www.mois.go.kr/gpms/view/jsp/rss/rss.jsp?ctxCd=1012) |
| 산림청 board | `searchWrd` | `ntcStartDt`/`ntcEndDt` | none | [LIVE](https://www.forest.go.kr/kfsweb/cop/bbs/selectBoardList.do?bbsId=BBSMSTR_1036&mn=NKFS_04_02_01) |
| 파주시 API | none seen | `bgngYmd`/`endYmd` | implicit (one city) | [LIVE](https://www.data.go.kr/data/15159546/openapi.do) |
| 경남 / 대구 동구 APIs | none seen | none seen | implicit | [LIVE](https://www.data.go.kr/data/15062546/openapi.do) |

- Note on testing: Korean query values must be UTF-8 percent-encoded. korea.kr returned 0 results when Git Bash on Windows passed CP949 bytes, and 103 with UTF-8. — [press list](https://www.korea.kr/briefing/pressReleaseList.do)
- The forest date-range parameters were sent in the test, but I did not separately confirm that they narrow the result count. — [board](https://www.forest.go.kr/kfsweb/cop/bbs/selectBoardList.do?bbsId=BBSMSTR_1036&mn=NKFS_04_02_01)

### Inferences
- The practical design is collect-then-match: poll a feed or list periodically, store title/link/publisher/date (use body text only transiently or not at all), and match to events by 시군구/읍면동 name plus disaster type within a time window. This avoids per-event queries and one-month window limits.
- Short region names are ambiguous (중구, 동구, 고성), so require 시도 context or a second term.
- Suggested priority: (1) safekorea news for real news with links, (2) 행안부 RSS + korea.kr search (or the policy-news API) as clearly licensed government releases, (3) 산림청 for 산불, (4) local APIs only where cheap. Treat safetydata as a backup or for text matching because it has no links.

### Gaps
- safekorea history depth (how far back searches go) and rate limits are unknown; none are published that I found.
- Recall for very local incidents was not measured for any source. A useful next test is to take 30 to 50 real events from the project database and count how many get at least one relevant hit per source.
- Probing volume note: korea.kr, data.go.kr, safetydata and safekorea received more than a few requests each (roughly 10 to 25, read-only, no accounts, no keys, no personal data). Raw responses are in `C:\tmp\govsrc.UCS5zX` (untrusted web content).
