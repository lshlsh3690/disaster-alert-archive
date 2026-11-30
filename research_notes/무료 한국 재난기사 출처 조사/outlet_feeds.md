# Korean news outlets as a free source of disaster news (RSS / crawling)

Checked 2026-11-29. Evidence tags: **[LIVE]** = I fetched the official page/file (curl with a generic user agent, or WebFetch). **[SECONDARY]** = search-result summary or a third party's page. Korean quotes are verbatim; English glosses are mine. This is not legal advice.

Method limits: I did not fetch content from sites whose robots.txt blocks Claude/Anthropic bots or all non-whitelisted bots (yna.co.kr, news.kbs.co.kr, imnews.imbc.com, kyeonggi.com, kwnews.co.kr, knnews.co.kr, nocutnews.co.kr, fpn119.co.kr); only their robots.txt was read. WebSearch also refused a yna.co.kr domain filter ("not accessible to our user agent"). One exception to note: newstapa.org lists ClaudeBot/anthropic-ai as disallowed, but a single WebFetch of its usage-principles page succeeded.

## Q1. Does any outlet permit another website to store and publicly display its headlines with links, free of charge?

### Takeaway
No mainstream outlet checked grants this. The only explicit grant verified is SBHNews (CC BY 4.0, small site of unverified credibility); 참세상 (non-commercial license) and 뉴스타파 (non-commercial, no-derivatives) are open-ish but are poor sources for local incidents. SBS limits RSS to personal use, Newsis bans automated collection including hyperlinks, and the other major outlets carry "no reproduction/redistribution" notices.

### Cited Findings

#### Outlet table A: RSS and keyword search (all [LIVE] unless marked)

| Outlet | RSS tested and what I saw | Keyword search page and robots status | Verdict for "store + display headline links" |
|---|---|---|---|
| 연합뉴스 | Not fetched (blocks Claude bots) | `/search/` disallowed for all agents — [robots](https://www.yna.co.kr/robots.txt) | No permission found; terms not verified |
| KBS (news) | Not fetched (blocks Claude bots) | `search.do` paths disallowed — [robots](https://news.kbs.co.kr/robots.txt) | No permission found |
| KBS 재난포털 | No RSS link found in the home page HTML — [d.kbs.co.kr](https://d.kbs.co.kr/) | none found | Footer prohibits reuse |
| MBC | Not fetched | All non-whitelisted bots banned — [robots](https://imnews.imbc.com/robots.txt) | Crawling refused |
| SBS | 200 XML. [사회 section](https://news.sbs.co.kr/news/SectionRssFeed.do?sectionId=03&plink=RSSREADER): 29 items. [newsflash](https://news.sbs.co.kr/news/newsflashRssFeed.do?plink=RSSREADER): ~100 items. Full list on [RSS page](https://news.sbs.co.kr/news/rss.do) | `/news/search/result.do?query=` returns 200, not disallowed; results load by AJAX (`ajax/getSearchData.do`, not called) — [page](https://news.sbs.co.kr/news/search/result.do?query=%ED%99%94%EC%9E%AC) | Personal non-commercial only |
| YTN | No RSS found (two guessed URLs 404, no RSS link on home page) — [ytn.co.kr](https://www.ytn.co.kr/) | `/search/index.php?q=` returns 200, not disallowed; result links not verified — [page](https://www.ytn.co.kr/search/index.php?q=%ED%99%94%EC%9E%AC) | Footer prohibits reuse |
| 연합뉴스TV | 200 XML. [latest](https://www.yonhapnewstv.co.kr/browse/feed/), [사회](https://www.yonhapnewstv.co.kr/category/news/society/feed/), [지역](https://www.yonhapnewstv.co.kr/category/news/local/feed/): 11 items each; items carry description text | `/search/` disallowed — [robots](https://www.yonhapnewstv.co.kr/robots.txt) | Commercial use banned; no affirmative grant |
| 뉴시스 | 200 XML. [society](https://www.newsis.com/RSS/society.xml), [country](https://www.newsis.com/RSS/country.xml): 100 items each. List: [/RSS/](https://www.newsis.com/RSS/) | `/search/` disallowed — [robots](https://www.newsis.com/robots.txt) | Explicitly prohibited by terms |
| 뉴스1 | RSS 2.0 at [/api/feeds/google/](https://www.news1.kr/api/feeds/google/) (lastBuildDate 29 Nov 15:52), reached via the sitemap index listed in robots; category variants `?category_id=` | `/search` disallowed — [robots](https://www.news1.kr/robots.txt) | Footer prohibits reuse |
| 매일신문 (대구) | 200 XML, [/rss](https://www.imaeil.com/rss): 243 items | not tested | Copyright notice, no grant found |
| 제주의소리 | 200 XML, [allArticle.xml](https://www.jejusori.net/rss/allArticle.xml): 50 | only `/admin/` disallowed — [robots](https://www.jejusori.net/robots.txt) | Prior consent required |
| 전남일보 | 200 XML, [allArticle.xml](https://www.jnilbo.com/rss/allArticle.xml): 50 | only `/admin/` — [robots](https://www.jnilbo.com/robots.txt) | "All rights reserved" in feed |
| 대전일보 | 200 XML, [allArticle.xml](https://www.daejonilbo.com/rss/allArticle.xml): 50 | only `/admin/` — [robots](https://www.daejonilbo.com/robots.txt) | "All rights reserved" in feed |
| 강원도민일보 | 200 XML, [allArticle.xml](https://www.kado.net/rss/allArticle.xml): 50 | `/search_yonhap/` disallowed — [robots](https://www.kado.net/robots.txt) | "All rights reserved" in feed |
| 안전신문 (disaster/safety) | 200 XML, [allArticle.xml](https://www.safetynews.co.kr/rss/allArticle.xml): 50 | only `/admin/` — [robots](https://www.safetynews.co.kr/robots.txt) | Prior consent required |
| 세이프타임즈 (safety) | 200 XML, [allArticle.xml](https://www.safetimes.co.kr/rss/allArticle.xml): 50 | `/news/articleList.html?sc_word=` allowed and returned article links in server HTML — [search](https://www.safetimes.co.kr/news/articleList.html?sc_word=%ED%99%94%EC%9E%AC&view_type=sm) | Prior consent required |
| FPN 소방방재신문 | Not fetched | `User-agent: * Disallow: /` — [robots](https://www.fpn119.co.kr/robots.txt) | Crawling refused |
| 오마이뉴스 | 200 XML, [feed](https://rss.ohmynews.com/rss/ohmynews.xml): 20 | `/NWS_Web/Search/` disallowed — [robots](https://www.ohmynews.com/robots.txt) | "All rights reserved" in feed |
| 프레시안 | 200 XML, [feed](https://www.pressian.com/api/v3/site/rss/news): 25; list at [/rss](https://www.pressian.com/rss) | `/pages/search` disallowed — [robots](https://www.pressian.com/robots.txt) | No reuse clause found on RSS page |
| 비마이너 | 200 XML, [allArticle.xml](https://www.beminor.com/rss/allArticle.xml): 50 | only `/admin/` — [robots](https://www.beminor.com/robots.txt) | Prior consent required |
| 단비뉴스 | 200 XML, [allArticle.xml](https://www.danbinews.com/rss/allArticle.xml): 50 | `/admin/`; GPTBot banned — [robots](https://www.danbinews.com/robots.txt) | Prior consent required |
| 슬로우뉴스 | 200 RSS, [/feed](https://slownews.kr/feed): 20 | only `/wp-admin/` — [robots](https://slownews.kr/robots.txt) | Terms require prior consent |
| 참세상 | 200 RSS, [/feed/](https://newscham.net/feed/): 10 | only `/wp/wp-admin/` — [robots](https://newscham.net/robots.txt) | Non-commercial open license |
| 뉴스타파 | Not probed | `/search` disallowed; Claude/GPT bots banned — [robots](https://newstapa.org/robots.txt) | Non-commercial, no derivatives |
| 위키트리 | `/rss` returned 404 | `/search`, `/print/` disallowed — [robots](https://www.wikitree.co.kr/robots.txt) | No open license found |
| SBHNews | 200 RSS, [/feed.xml](https://www.sbhnews.com/feed.xml): 100 | robots `Allow: /`, `/api/` disallowed — [robots](https://www.sbhnews.com/robots.txt) | CC BY 4.0 (explicit grant) |

#### robots.txt quotes (all [LIVE])

- 연합뉴스, `User-agent: *`: `Allow:/`, `Disallow: /*?*cp=`, `Disallow: /search/`, `Disallow: /search/*?*query=`, also `/did/ /program/ /web/ /changwon/ /gangwon-do/`, some `/view/AEN*`-style language editions and a list of individual articles. `anthropic-ai`, `ClaudeBot`, `Claude-Web`: `Disallow: /`. No wildcard rule blocks `/rss/` or `/view/AKR...` generally — [robots](https://www.yna.co.kr/robots.txt)
- KBS news, `*`: `Allow: /`, `Disallow: /resources /api /sokbo /external /preview /news/pc/search/search.do /news/mobile/search/search.do /search/search.do`. A long AI-bot block list (anthropic-ai, ClaudeBot, GPTBot, Scrapy, etc.) has `Disallow: /` — [robots](https://news.kbs.co.kr/robots.txt)
- KBS 재난포털: `Allow : /`, `Disallow: /broadcast/*` — [robots](https://d.kbs.co.kr/robots.txt)
- MBC: only Naver (Yeti), Daum, Google have path rules; then `# Deny all other bots` / `User-agent: *` / `Disallow: /` — [robots](https://imnews.imbc.com/robots.txt)
- SBS, `*`: `Allow: /news/*` etc.; disallows only a few story/log patterns; RSS URLs are even listed as `Sitemap:` entries — [robots](https://news.sbs.co.kr/robots.txt)
- YTN, `*`: disallows `/_batjob /_comm /_prog /_newsletter /_js /css /bbs /dan /community /member2` etc.; no search or `/_ln/` article rule — [robots](https://www.ytn.co.kr/robots.txt)
- 연합뉴스TV, `*`: `Disallow: /replist/ /yn/v1/ /search/ /tipOff/add /viewer/board/ /notice/` — [robots](https://www.yonhapnewstv.co.kr/robots.txt)
- 뉴시스, `*`: `Disallow: /common/ /search/ /ar_detail/` — [robots](https://www.newsis.com/robots.txt)
- 뉴스1, `*`: `Disallow: /ads /jebo /search` — [robots](https://www.news1.kr/robots.txt)
- 매일신문, `*`: `Disallow: /wcms_ad.php /api.php` — [robots](https://www.imaeil.com/robots.txt)

#### Terms of use quotes

- **SBS** [LIVE]: "SBS 뉴스의 RSS 서비스는 개인 이용자의 비상업적 사용에만 허가되어 있습니다. 상업적으로 사용이 필요할 경우 사전에 담당자에게 문의바랍니다." (RSS permitted only for personal users' non-commercial use.) — [SBS RSS page](https://news.sbs.co.kr/news/rss.do)
- **연합뉴스TV** [LIVE]: "※ 주의 : 영리목적의 배포 및 사용을 금합니다." (No distribution/use for profit.) Same page footer: "무단 전재, 재배포 및 이용(AI 학습 포함) 금지" — [RSS page](https://www.yonhapnewstv.co.kr/add/rss)
- **뉴시스** [LIVE], 제4장 AI 학습 및 크롤링 제한: the company does not allow the following (except search indexing permitted by robots.txt): "1-1. 로봇, 매크로, 스파이더, 스크래퍼 등 자동화 도구를 활용하여 콘텐츠를 모니터링, 복제, 수집, 확인, 정리, 사용하는 등의 행위" / "1-2. 텍스트, 하이퍼링크, 이미지, 동영상, 소스코드 등 데이터를 형태에 관계없이 추출하는 모든 행위" / "1-3. ...크롤링 등의 행위는 (영리, 비영리, 공익 목적 등) 그 목적에 관계 없이 회사와 반드시 사전에 서면 합의해야 합니다." — [Newsis policy](https://mobile.newsis.com/policy/)
- **KBS 재난포털** [LIVE]: footer "무단 전재, 재배포 및 이용(AI 학습 포함) 금지" — [d.kbs.co.kr](https://d.kbs.co.kr/)
- **YTN** [LIVE]: "무단 전재, 재배포 및 AI 데이터 활용 금지" — [YTN](https://www.ytn.co.kr/info/policy.php)
- **뉴스1** [LIVE]: "무단 사용 및 재배포, AI학습 활용 금지." — [news1.kr](https://www.news1.kr/)
- **안전신문 / 세이프타임즈 / 제주의소리** [LIVE], identical template clause: "서비스 내 모든 저작물은 회사의 승낙 없이 복제, 출판, 전송, 배포, 판매, 변형, 방송 등의 행위를 금지합니다." and after approval "반드시 출처를 표시해야 합니다." — [안전신문](https://www.safetynews.co.kr/com/copyright.html), [세이프타임즈](https://www.safetimes.co.kr/com/copyright.html), [제주의소리](https://www.jejusori.net/com/copyright.html). 비마이너 and 단비뉴스 pages carry the same template (company copyright, approval needed) — [비마이너](https://www.beminor.com/com/copyright.html), [단비뉴스](https://www.danbinews.com/com/copyright.html)
- **슬로우뉴스** [LIVE via WebFetch]: terms Article 10 requires prior consent: "회사, 콘텐츠 제공처, 광고주의 사전 승낙 없이 복제, 출판, 전송, 배포" (excerpt). No CC license found on terms page or home page HTML — [slownews.kr/terms](https://slownews.kr/terms)
- **참세상** [LIVE]: "민중언론참세상이 생산하는 모든 컨텐츠는 별도의 표시가 없는 한 '정보공유라이선스 2.0 : 영리금지'를 따른다." (Information Share License 2.0, non-commercial.) — [about](https://newscham.net/about/)
- **뉴스타파** [LIVE via WebFetch]: "뉴스타파 콘텐츠를 사용할 경우, 반드시 아래와 같이 출처 표기를 해야합니다." / "뉴스타파 저작물은 영리 목적으로 이용할 수 없습니다." / "뉴스타파 저작물을 리믹스, 변형하거나 2차적 저작물을 작성하였을 경우 그 결과물을 공유할 수 없습니다." The fetched text did not name a CC label — [usage principles](https://newstapa.org/page/using). A search summary mentioned a content-use application form [SECONDARY] — same URL.
- **SBHNews** [LIVE via WebFetch]: "SBHNews가 권리를 보유한 공개 기사, 요약, 자체 제작 그래픽과 데이터는 Creative Commons Attribution 4.0 International(CC BY 4.0)로 제공합니다." Attribution needs "출처명: SBHNews", "원문 기사 제목과 canonical URL", license name and link, and disclosure of changes. "RSS와 사이트맵을 우선 사용하고 캐시·조건부 요청으로 중복 호출을 줄이며, 429 응답과 Retry-After를 준수해 주세요." — [copyright](https://www.sbhnews.com/copyright). Data-use page: "RSS와 사이트맵에서 시작해 공개 기사 전체를 자동 수집·보관하고 검색 서비스에 활용할 수 있습니다." Third-party photos/quotes and logos are excluded; no implying endorsement — [data-use](https://www.sbhnews.com/data-use)
- **SBHNews caveats** [LIVE]: describes itself as "국제 정치 전문 디지털 언론. 실시간 지도 기반 속보 뉴스 플랫폼" — [home](https://www.sbhnews.com/). Operator "Citronnier, Inc."; the about page lists no address or Korean internet-newspaper registration number and does not say how articles are produced — [about](https://www.sbhnews.com/about). Its feed does contain Korean local incidents tagged `<category>disaster</category>`, e.g. "부산 해운대 호텔 뷔페 주방 화재…10분 만에 자체 진화" — [feed](https://www.sbhnews.com/feed.xml)

#### Industry-wide rules (apply when an outlet says nothing more)

From a "디지털 뉴스콘텐츠 이용규칙 개정(안)" reproduced on an outlet's copyright page [LIVE page; issuing body and current legal status not verified] — [Dailian](https://www.dailian.co.kr/info/copyright):
- Public-interest/non-profit use still needs permission: "공익·비영리 목적의 이용이라 하더라도 뉴스기사를 이용할 때는 원칙적으로 저작권자의 허락이 필요함."
- Linking to an outlet's home page (simple link) is free.
- Deep links: "현재까지는 직접링크도 저작권법상의 복제·전송에는 해당되지 않는다는 것이 법원의 판단이지만, 직접링크를 업무적 또는 상업적으로 이용하여 경제적 이득을 취했을 경우에는 ... 손해배상 책임을 질 수 있다."
- Listed example of business use of deep links: "직접링크 방식으로 해당 기관(회사)의 관련기사를 모아 사내게시판 또는 홈페이지에 게시한 경우"
- RSS: "RSS 서비스는 이용자가 개인 PC 등 한정된 공간 안에서 뉴스 콘텐츠를 개인적으로 구독 이용하는 데 그쳐야 하며 ... 저작권자의 허락 없이 공중에 배포하거나 제3자에 대하여 다시 재(再)RSS서비스를 하는 행위는 ... 금지된다."
- Applies to many-visitor community sites "공개 및 영리의 목적 유무에 상관없이".

### Inferences
- A public website that stores RSS items and shows them to visitors is not "personal use" in the sense of SBS's clause or the industry RSS rule, even though it is non-commercial.
- "No commercial distribution" (연합뉴스TV) is not the same as granting non-commercial redistribution, especially next to the "무단 전재, 재배포 및 이용 금지" footer.
- Storing only title + URL + publisher + date and linking out is lower-risk than copying text or photos, because the industry document itself reports courts treating deep links as neither reproduction nor transmission. That is a legal-risk argument, not a license; headline copyrightability was not researched here.
- Newsis should be excluded: its terms name hyperlink extraction by automated tools regardless of non-profit purpose.
- Small ndsoft-style outlets (안전신문, 세이프타임즈, regional papers) require "승낙", so an e-mail request is a plausible free route; none was tested.
- SBHNews's license is real on paper, but a CC grant only covers rights SBHNews actually holds. Its unclear production method (feed items read like short summaries of incidents also reported elsewhere; my inference, unverified) makes it risky as a sole or authoritative source for a safety site.

### Gaps
- 연합뉴스, KBS news and MBC terms of use and RSS pages: not fetched because robots.txt refuses this agent. Whether their RSS feeds currently work is unverified.
- Full SBS, YTN, 뉴스1, 프레시안, 오마이뉴스, 매일신문 terms clauses on linking/headlines: only the RSS notice or footer was obtained (several terms pages are script-rendered or yielded no matching clause).
- Exact permissions of 정보공유라이선스 2.0 영리금지 (the license text was not retrieved).
- 위키트리 reuse terms (terms live in a script-rendered page; search found nothing).
- No outlet-specific clause on "headline + link only" display was found for any outlet.

## Q2. Which disaster-focused feeds exist, and how complete are they for local incidents?

### Takeaway
No dedicated free-to-reuse disaster RSS feed was verified; KBS 재난포털 showed no RSS link, and the safety trade papers' feeds are mostly general/industry news. General feeds hold only a few hours of items, so any RSS approach needs frequent polling and cannot backfill older events.

### Cited Findings

Feed window and disaster-word headline count, measured once on 2026-11-29 [LIVE]. "Disaster words" is a crude title match on 화재, 산불, 호우, 폭우, 태풍, 지진, 붕괴, 침수, 강풍, 폭발, 실종, 정전, 대설, 싱크홀.

| Feed | Items | Oldest → newest | Titles with disaster words |
|---|---|---|---|
| [SBS 사회](https://news.sbs.co.kr/news/SectionRssFeed.do?sectionId=03&plink=RSSREADER) | 29 | 11-29 09:22 → 15:25 | 4 |
| [SBS newsflash](https://news.sbs.co.kr/news/newsflashRssFeed.do?plink=RSSREADER) | 100 | 11-29 00:59 → 15:48 | 12 |
| [연합뉴스TV 지역](https://www.yonhapnewstv.co.kr/category/news/local/feed/) | 11 | 11-29 11:10 → 15:01 | 5 |
| [뉴시스 society](https://www.newsis.com/RSS/society.xml) | 100 | 11-29 00:00 → 15:49 | 2 |
| [뉴시스 country](https://www.newsis.com/RSS/country.xml) | 100 | 11-29 09:25 → 15:49 | 6 |
| [매일신문](https://www.imaeil.com/rss) | 243 | 11-27 15:55 → 11-29 15:43 | 8 |
| [안전신문](https://www.safetynews.co.kr/rss/allArticle.xml) | 50 | 11-25 16:59 → 11-27 18:16 | 9 |
| [세이프타임즈](https://www.safetimes.co.kr/rss/allArticle.xml) | 50 | 11-26 13:52 → 11-28 16:13 | 3 |
| [제주의소리](https://www.jejusori.net/rss/allArticle.xml) | 50 | 11-26 17:23 → 11-28 19:22 | 2 |
| [전남일보](https://www.jnilbo.com/rss/allArticle.xml) | 50 | 11-29 13:47 → 15:48 | 4 |
| [대전일보](https://www.daejonilbo.com/rss/allArticle.xml) | 50 | 11-29 02:57 → 06:40 | 0 |
| [강원도민일보](https://www.kado.net/rss/allArticle.xml) | 50 | 11-29 11:18 → 15:13 | 0 |
| [오마이뉴스](https://rss.ohmynews.com/rss/ohmynews.xml) | 20 | 11-29 11:30 → 15:27 | 0 |
| [프레시안](https://www.pressian.com/api/v3/site/rss/news) | 25 | 11-29 11:20 → 15:49 | 0 |
| [참세상](https://newscham.net/feed/) | 10 | 11-26 10:27 → 11-27 16:39 | 1 |
| [SBHNews](https://www.sbhnews.com/feed.xml) | 100 | 11-28 11:10 GMT → 11-29 06:25 GMT | not measured |

- Local incidents seen live in the 연합뉴스TV 지역 feed: 부안 서해안고속도로 다중 추돌, 경주 산불, 성주 사찰 화재, 제주 강풍 피해 — [feed](https://www.yonhapnewstv.co.kr/category/news/local/feed/) [LIVE]
- 뉴시스 society and country feeds shared 28 of 100 article IDs at the time of the check — [society](https://www.newsis.com/RSS/society.xml), [country](https://www.newsis.com/RSS/country.xml) [LIVE]
- KBS 재난포털 home is titled "KBS 재난포털"; its HTML linked to CCTV streams and a KBS news category page (`ctcd=0095`), with no RSS link found — [d.kbs.co.kr](https://d.kbs.co.kr/) [LIVE]
- 정책브리핑 (government, not a news outlet) posted "정책브리핑 RSS 서비스 제공 중단 안내" dated 2026-07-01 — [notice list](https://m.korea.kr/etc/noticeList.do); its [old RSS page](https://www.korea.kr/etc/rss.do) redirects to the main page with the same banner [LIVE]

### Inferences
- Several feeds roll over within about 2 to 7 hours (전남일보 about 2 h, 연합뉴스TV 지역 about 4 h), so polling every few minutes to an hour would be needed to avoid misses.
- RSS cannot be queried by event keyword; matching would be done locally against stored items, and events older than the feed window cannot be filled.
- Safety trade papers are slow and weekend-sparse (안전신문's newest item was Friday 11-27) and include much corporate/institutional news, so they are weak for "this fire in this 시군구".
- Combining 연합뉴스TV 지역, SBS and several regional papers would improve coverage, but each has its own reuse restriction.

### Gaps
- A single snapshot on a Sunday afternoon; coverage and recall against actual disaster-alert events were not measured.
- KBS disaster-news RSS (if one exists under news.kbs.co.kr) could not be checked; web search found no official page.
- Regional broadcasters (KNN, TBC, TJB, JIBS, KBC etc.) were not probed.
- 부산일보 and 중도일보: only the guessed `/rss/` path was tried (404); real feed URLs unknown.
- 경기일보, 강원일보, 경남신문, 노컷뉴스: content not fetched because robots.txt blocks ClaudeBot — [경기일보](https://www.kyeonggi.com/robots.txt), [강원일보](https://www.kwnews.co.kr/robots.txt), [경남신문](https://www.knnews.co.kr/robots.txt), [노컷뉴스](https://www.nocutnews.co.kr/robots.txt)

## Q3. Are there feeds covering many local outlets that permit reuse? Is any outlet explicitly open-licensed?

### Takeaway
I found no multi-outlet local-news feed that permits redistribution. Explicitly open-licensed Korean sources found: SBHNews (CC BY 4.0), 참세상 (non-commercial), and 뉴스타파 (non-commercial, no-derivatives conditions).

### Cited Findings
- SBHNews: CC BY 4.0 with RSS collection and storage explicitly allowed — [data-use](https://www.sbhnews.com/data-use), [copyright](https://www.sbhnews.com/copyright) [LIVE]
- 참세상: 정보공유라이선스 2.0 : 영리금지 for its own content unless otherwise marked — [about](https://newscham.net/about/) [LIVE]
- 뉴스타파: attribution, non-commercial, no sharing of derivatives — [usage principles](https://newstapa.org/page/using) [LIVE via WebFetch]
- 뉴스1 and 뉴시스 are national agencies with large feeds, but both restrict reuse — [news1.kr](https://www.news1.kr/), [Newsis policy](https://mobile.newsis.com/policy/) [LIVE]
- The industry rules say sites in other cases should link to the outlet's own site (simple link) and must not repost content, whether or not the site is commercial — [Dailian copyright page](https://www.dailian.co.kr/info/copyright) [LIVE]
- 빅카인즈 (KPF's news archive) was reported as free for member search and analysis downloads; search found no terms allowing external display of titles/links or API pricing [SECONDARY, weak] — [korea.kr news](https://m.korea.kr/news/policyNewsView.do?newsId=148941416)

### Inferences
- The open-licensed sources are national/international, advocacy or investigative outlets; none is a dependable feed for local 시군구-level incidents, with the possible but unverified exception of SBHNews.
- Practical options, in rough order of safety: (1) ask permission by e-mail from a few outlets with good local feeds (SBS newsservice@sbs.co.kr is published for business inquiries on its RSS page; regional ndsoft-style papers); (2) link out to an outlet's or search service's results page instead of storing headlines; (3) store title/link only from feeds without an explicit ban, accepting that this is tolerated at best, not licensed, with a takedown path.

### Gaps
- 빅카인즈 / BIGKinds Open API terms and any KPF headline-link licensing product were not verified.
- No search for university broadcasters or local-government news portals under 공공누리(KOGL) was completed; those would be official releases rather than press articles.
- Court rulings on headline copyright and deep-link aggregation were not researched from primary sources.
