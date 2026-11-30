"""Build the isolated third review from round two; never touches app routes."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1] / 'public/design-lab'
src, dst = root / 'round-2', root / 'round-3'
dst.mkdir(exist_ok=True)
(dst / 'shots').mkdir(exist_ok=True)
for name in ['ui.js', 'directions.js', 'index.html', 'gallery.css', 'references.md']:
    (dst/name).write_text((src/name).read_text(encoding='utf-8'), encoding='utf-8')
for path in src.glob('*.html'):
    if path.name != 'index.html':
        (dst/path.name).write_text(path.read_text(encoding='utf-8').replace('</head>', '<link rel="stylesheet" href="./refinements.css"></head>'), encoding='utf-8')

# First pass: normalize the existing design language, including responsive rules.
css = (src/'ui.css').read_text(encoding='utf-8')
css = css.replace("url('./fonts/", "url('../round-2/fonts/")
css = re.sub(r'font-size:(\d+(?:\.\d+)?)px', lambda m: f'font-size:{max(12,float(m[1])):g}px' if float(m[1]) else m[0], css)
css = re.sub(r'font:(\d+(?:\.\d+)?)px', lambda m: f'font:{max(12,float(m[1])):g}px', css)
css = re.sub(r'font-weight:(\d+)', lambda m: f'font-weight:{min(600,max(400,int(m[1])))}', css)
css = re.sub(r'letter-spacing:[^;}]+', 'letter-spacing:0', css)
def grid(m):
    prop, value = m[1], m[2]
    value = re.sub(r'(-?\d+(?:\.\d+)?)px', lambda n: f'{round(float(n[1])/4)*4:g}px' if abs(float(n[1]))>4 else n[0], value)
    return prop+':'+value
css = re.sub(r'(?<![\w-])(padding(?:-[\w]+)?|margin(?:-[\w]+)?|gap|row-gap|column-gap):([^;}]+)', grid, css)
css = css.replace('transition:.2s', 'transition:opacity 160ms cubic-bezier(.22,1,.36,1),transform 160ms cubic-bezier(.22,1,.36,1)')
css = css.replace('font-weight:400 900', 'font-weight:100 900')
(dst/'ui.css').write_text(css, encoding='utf-8')

js = (dst/'ui.js').read_text(encoding='utf-8')
js = js.replace('/* Round 2:', '/* Round 3 — Unslop refinement:')
js = js.replace('stroke-width="1.6"', 'stroke-width="1.5"').replace('width="${size}" height="${size}"', 'class="ui-icon" width="18" height="18"')
js = re.sub(r'<div class="summary-spark">.*?</div>', '', js)
js = re.sub(r'<radialGradient id="map-glow">.*?</radialGradient>', '', js)
js = js.replace('<circle cx="320" cy="280" r="300" fill="url(#map-glow)"/>','')
js = re.sub(r'<path class="map-route"[^>]+/>', '', js)
js = js.replace("['DESK','RADAR','INDEX','PORTAL','DAILY','PRESS','TIMELINE','ATLAS','CONSOLE','NEIGHBOR']", "['Desk','Radar','Index','Portal','Daily','Press','Timeline','Atlas','Console','Neighbor']")
replacements = {
    'PUBLIC SAFETY, OPEN RECORDS.':'재난문자를 기록합니다',
    'DISASTER ALERT ARCHIVE / ':'재난문자 기록 / ',
    "'THE RECORDS':'DAILY OVERVIEW'":"'문자 검색':'오늘의 현황'",
    '2026 / WEDNESDAY':'2026년 수요일',
    'PUBLIC INFORMATION. CLEARLY.':'지역 · 발송 시각 · 문자 원문',
    'REFERENCE: AWWWARDS':'참고한 디자인',
    'REPUBLIC OF KOREA':'대한민국 · 상황 지도',
    'THE PUBLIC RECORD':'전국 재난문자 · 11월 18일',
    'WEDNESDAY, NOVEMBER 18':'2026년 11월 18일 수요일',
    'REGIONAL OVERVIEW':'전국 지역별 기록',
    '01 / KOREA':'대한민국',
    'DISASTER ALERT OBSERVABILITY':'재난문자 수집 기록',
    'SAMPLE ENVIRONMENT':'디자인 샘플',
    'MESSAGES / TODAY':'오늘 수집한 문자',
    'RELATED EVENTS':'관련 사건',
    'ACTIVE REGIONS':'발송 지역',
    'LAST COLLECTED':'마지막 수집',
    'MESSAGE VOLUME':'시간대별 문자',
    'HOURLY / KST':'표시 중인 샘플 9건 · KST',
    'BY CATEGORY':'샘플의 재난 유형',
    'INCOMING MESSAGES':'수집한 문자',
    'OPEN ARCHIVE':'아카이브 열기',
    'ARCHIVE <span>/ 문자 검색':'기록 <span>/ 문자 검색',
    'DISASTER ALERT ARCHIVE':'날짜와 지역으로 찾기',
    '공공데이터로 연결하는 안전한 일상':'발송 지역과 원문을 함께 확인하세요',
    '우리 지역의 재난문자, 지금 확인하세요.':'우리 지역의 재난문자 찾기',
    '오늘의 안전 소식':'오늘 도착한 재난문자',
    '내가 궁금한 지역부터 확인해요.':'지역을 고르면 해당 지역의 문자를 모아 보여드려요',
    '궁금한 곳을 골라보세요.':'지역별 문자',
    '다시 읽고 싶은 문자는<br>보관해 두세요.':'보관한 문자',
    '지역에서 시작하는 재난 기록':'지역별 재난문자',
    '지금, 이웃 지역의 소식':'우리 동네에 도착한 문자',
    '같은 사건의 소식을<br>한 번에 볼 수 있어요.':'같은 사건의 문자 모아보기',
    '필요한 지역과 날짜의 재난문자를 찾아보세요.':'발송일, 지역, 재난 유형으로 기록을 좁혀보세요',
    '전체 조건</button>':'조건 초기화</button>',
    '공식 재난문자</span>':'재난문자 샘플</span>',
    '행정안전부 공식 데이터':'디자인 검토용 샘플',
    '<span class="console-cursor">_</span>':'',
    "${icon('inbox',33)}":'',
    '<div class="daily-bookmark">${icon(\'save\',30)}':'<div class="daily-bookmark">',
    '<div class="neighbor-side-note">${icon(\'save\',23)}':'<div class="neighbor-side-note">',
    'Design reference · Linear':'디자인 참고 · Linear',
    '17개 시·도':'지도는 위치 참고용',
}
for a,b in replacements.items(): js = js.replace(a,b)
# Short UI strings have no trailing period; source-message paragraphs retain punctuation.
js = re.sub(r'([^<>]*?)\.(</(?:h[1-3]|span|small|strong|button)>)', r'\1\2', js)
js = js.replace('표시할 문자가 없습니다.', '표시할 문자가 없습니다')
js = js.replace('사건을 기준으로 묶었습니다.', '같은 사건의 문자를 모았습니다')
js = js.replace('지역을 골라 기록을 확인하세요.', '발송 지역 위치')
js = js.replace('지역별로 문자를 모아볼 수 있어요.', '발송 지역으로 바로 좁혀보세요')
js = js.replace('같은 사건의 문자를 모았어요.', '여러 번 발송된 문자 묶음')
js = js.replace('오늘 00:00부터 집계했어요.', '오늘 00:00–14:35 기준')
js = js.replace('12개 시·도에서 도착했어요.', '12개 시·도 · 14:35 기준')
js = js.replace('<div class="press-graphic">${symbol(\'화재\')}<span>FIRE ALERT<br>SUWON, GYEONGGI</span><b>02</b></div>', '<div class="press-graphic"><div class="incident-label">수원시 · 화재 관련 문자</div><div class="incident-step"><time>12:10</time><div><strong>최초 안내</strong><p>동일 사건의 선행 문자 · 샘플 기록</p></div></div><div class="incident-step current"><time>14:18</time><div><strong>도로 우회 안내</strong><p>팔달구 화재로 소방 활동 중</p></div></div></div>')
# Geographic color now means a displayed sample exists, never a random shape index.
js = js.replace("(r,i)=>`<path d=\"${r.d}\" class=\"region-shape r${i%4}\"/>`", "r=>`<path d=\"${r.d}\" class=\"region-shape ${['11','26','41','44','47','51'].includes(r.code)?'has-record':''}\"/>`")
js = js.replace('지역별 재난문자 샘플 분포','샘플 문자에 포함된 지역 위치')
js = js.replace('<span>행정구역별 발송 현황</span>', '<span class="map-legend"><i></i> 표시된 샘플의 발송 지역</span>')
# The existing sample list is the sole source for the small histogram.
old = "${[3,5,2,3,4,7,12,9,15,21,17,26,37,24,48,41,31,54,72,51,83,67,94,65].map((n,i)=>`<div style=\"--height:${n}%\"><span>${i%6===0?String(i).padStart(2,'0')+':00':''}</span></div>`).join('')}"
new = "${Array.from({length:15},(_,h)=>{const count=items.filter(r=>Number(r.time.split(':')[0])===h).length;return `<div class=\"${h===14?'current-hour':''}\" style=\"--height:${count/3*100}%\"><span>${count?count+'건':''}</span></div>`;}).join('')}"
assert old in js
js = js.replace(old,new).replace('<span>06:00</span><span>12:00</span><span>14:35</span>', '<span>04:00</span><span>08:00</span><span>12:00</span><span>14시</span>')
js = js.replace('${[50,40,31,26][i]}', '${items.filter(r=>r.type===t).length}').replace('${[34,27,21,18][i]}%', '${Math.round(items.filter(r=>r.type===t).length/items.length*100)}%')
# Give every preview an unmistakable, unobtrusive sample indicator above the fold.
js = js.replace('${brand()}<nav aria-label="주 메뉴">', '${brand()}<span class="sample-label">디자인 샘플</span><nav aria-label="주 메뉴">')
js = js.replace('${brand()}${searchbox()}', '${brand()}<span class="sample-label">디자인 샘플</span>${searchbox()}')
js = js.replace("${i===6?'aria-current=\"date\"':''}", "${state.date==='2026-11-'+(12+i)?'aria-current=\"date\"':''}")
js = js.replace('<span>오후 2시</span><i></i><b>새 문자 3건</b>', '<span>시간순 수신 기록</span><i></i><b>${matches().length}개 문자</b>')
js = js.replace('class="event-card ${r.type', 'class="event-card ${r.level===\'긴급재난\'?\'is-urgent\':\'\'} ${r.type')
js = js.replace('12<span>/17</span>', '12')
(dst/'ui.js').write_text(js, encoding='utf-8')

gallery = (dst/'gallery.css').read_text(encoding='utf-8').replace("url('./fonts/", "url('../round-2/fonts/")
gallery += '''\n/* Unslop review gallery: clear labels, no tinted low-contrast chrome. */
body{background:#fafafa;color:#23272b}header small,header>span,.gallery-intro>p,.gallery-intro>div>p,.reference-strip>span,.reference-strip small,.direction-heading>p,.direction h2 small,.gallery-options,.shot-caption,.shot-caption>a,.original-link,.direction-reference,footer{color:#62676d}header,main{padding-left:32px;padding-right:32px}.gallery-intro{padding:32px 0}.gallery-intro h1{font-size:40px;font-weight:500;letter-spacing:-1px}.direction-heading>p{font-size:13px}.direction{border-top:1px solid #aeb3b7}.direction-nav a{font-size:12px;color:#434b52;border-color:#d9dde0;background:#fff}.direction-nav b{color:#646d73}.shot-caption>span:first-child{font-size:12px;letter-spacing:0;color:#62676d}.shot-caption>span:nth-child(2),.shot-caption>a,.original-link{font-size:12px}.gallery-options{font-size:13px}.gallery-options label{font-size:13px;color:#343b42}.direction-reference{font-size:12px}.direction-reference>span{font-size:12px;color:#62676d}.refinement-note{font-size:13px;color:#4a5258;line-height:1.7;margin:0 0 20px}.review-tools{display:flex;align-items:center;gap:20px;padding:16px 0;border-top:1px solid #d9dde0;font-size:13px}.review-tools a{text-decoration:underline;text-underline-offset:4px}.review-tools label{margin-left:auto;display:flex;align-items:center;gap:8px}.compact .direction h2 small,.compact .direction-reference{font-size:11px}.compact .shot-caption>span:first-child,.compact .shot-caption>span:nth-child(2),.compact .shot-caption>a,.compact .original-link{font-size:10px}.compact .refinement-note{font-size:11px;margin-bottom:12px}.gallery-mark{font-weight:600}a:focus-visible,input:focus-visible{outline:2px solid #2a5e77;outline-offset:4px}@media(max-width:600px){header,main{padding-left:20px;padding-right:20px}.review-tools{flex-wrap:wrap}.review-tools label{margin-left:0}.gallery-intro h1{font-size:30px}.direction-heading>p{font-size:13px}}
'''
(dst/'gallery.css').write_text(gallery,encoding='utf-8')
notes = [
 '240px 탐색 영역과 원문 중심의 3단 구성 · 작은 글자·옅은 대비·장식 그래프 정리',
 '중성 차콜 지도와 명확한 선택 표시 · 빛 번짐·의미 없는 연결선 제거',
 '유형 심벌은 유지하고 긴급 문자 한 곳에만 색 강조 · 종이 질감과 회전 제거',
 '검색 입력과 발송 기록의 우선순위 강화 · 숫자와 본문의 대비·정렬 통일',
 '파란 통계 박스를 숫자 중심으로 정리 · 지역 선택과 문자 읽기 크기 조정',
 '큰 화재 장식 대신 발송 시간 기록 · 제목 무게와 다단 편집의 간격 조정',
 '날짜 선택과 수신 시간축 강조 · 반복 카드 테두리와 불필요한 라벨 축소',
 '색에 의미가 있는 지역 지도 · 중성 배경과 읽을 수 있는 지역명·문자 본문',
 '차콜 화면과 실제 샘플 9건의 시간대 차트 · 영문 장식 라벨·다색 막대 정리',
 '발송 기관과 원문을 중심으로 한 게시판 · 갈색 보조 글자의 대비와 여백 개선',
]
directions = (dst/'directions.js').read_text(encoding='utf-8')
for i,line in enumerate([l for l in directions.splitlines() if '{id:' in l]):
    amended = line.replace("description:", "refinement:"+repr(notes[i])+",description:")
    directions=directions.replace(line,amended)
(dst/'directions.js').write_text(directions,encoding='utf-8')
html = (dst/'index.html').read_text(encoding='utf-8')
html=html.replace('DESIGN EXPLORATION / 02','Unslop / 03').replace('10 STYLES × 2 PAGES = 20 SCREENS','10개 스타일 × 2페이지 · 20장')
html=html.replace('디자인 비교 · 두 번째 탐색','디자인 비교 · Unslop 다듬기').replace('같은 서비스.<br>열 가지 다른 인터페이스.','10개 스타일, 다시 다듬었습니다')
html=html.replace('REFERENCE LIBRARIES','참고 사이트').replace('참고·구현 기록 ↗','참고·구현 기록 ↗')
html=html.replace('<nav class="direction-nav"', '<div class="review-tools"><a href="./unslop-report.md">수정 내역 · 9단계 검토</a><a href="../round-2/index.html">이전 시안</a><label><input id="before" type="checkbox"> 이미지 수정 전 보기</label></div><nav class="direction-nav"')
html=html.replace('<div class="paired-shots">','<p class="refinement-note">${d.refinement}</p><div class="paired-shots">')
html=html.replace("j===0?'HOME':'ARCHIVE'", "j===0?'홈':'검색'")
html=html.replace('loading="lazy"','loading="eager"')
html=html.replace('</script></body>', '''document.querySelector('#before').addEventListener('change',e=>{document.querySelectorAll('.shot-image img').forEach(img=>{const filename=img.src.split('/').pop();img.src=(e.target.checked?'../round-2/shots/':'./shots/')+filename;});});
</script></body>''')
html=html.replace('총 20장 · 모든 문자', '총 20장 · Unslop by Damir Sokolovsky (CC BY 4.0) · 모든 문자')
(dst/'index.html').write_text(html,encoding='utf-8')
print('Created 10 refined home/archive studies in',dst)
