#!/usr/bin/env python3
"""재난문자 번역 비교: 기준선 gpt-4o, 싼 LLM, Azure Translator.

    python3 compare.py --dry-run     # 키와 호출 없이 예상 비용만
    python3 compare.py --limit 3     # 3건만 먼저
    python3 compare.py               # 100건. 이미 성공한 호출은 다시 하지 않는다

키는 환경변수가 없으면 화면에 보이지 않게 입력받고, 어느 파일에도 쓰지 않는다.
표준 라이브러리만 쓴다.
"""
import argparse, getpass, hashlib, html, http.client, json, os, random, re, sys, textwrap, time, unicodedata
import urllib.error, urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
JAVA = HERE.parents[1] / "src/main/java/com/disaster/alert/alertapi/global/translation/OpenAiTranslationClient.java"

LANGS = {"EN": "영어", "JA": "일본어", "ZH": "중국어 간체"}   # OpenAiTranslationClient.LANGUAGE_NAMES
AZURE_CODES = {"EN": "en", "JA": "ja", "ZH": "zh-Hans"}
BASELINE = "gpt-4o"
AZURE = "azure"
# 100만 토큰당 달러(입력, 출력). Azure 는 100만 자당 달러. 2026-12-25 확인
PRICES = {"gpt-4o": (2.50, 10.00), "gpt-6-luna": (0.10, 0.50), "gpt-5.6-luna": (0.20, 1.20),
          "gpt-6.1-terra": (1.00, 5.00)}
AZURE_PRICE = 10.0

# 원문에 키가 있으면 번역에 값 중 하나가 있어야 한다. 사람이 볼 곳을 찾는 용도이고 정답은 아니다.
TERMS = {
    "폭염": {"EN": ["heat wave", "heatwave"], "JA": ["猛暑"], "ZH": ["高温"]},
    "한파": {"EN": ["cold wave", "cold snap"], "JA": ["寒波"], "ZH": ["寒潮"]},
    "호우": {"EN": ["heavy rain", "torrential rain", "downpour"], "JA": ["大雨", "豪雨"], "ZH": ["暴雨", "强降雨"]},
    "대설": {"EN": ["heavy snow"], "JA": ["大雪"], "ZH": ["大雪", "暴雪"]},
    "강풍": {"EN": ["strong wind", "gale", "high wind"], "JA": ["強風"], "ZH": ["大风", "强风"]},
    "태풍": {"EN": ["typhoon"], "JA": ["台風"], "ZH": ["台风"]},
    "지진": {"EN": ["earthquake"], "JA": ["地震"], "ZH": ["地震"]},
    "산불": {"EN": ["wildfire", "forest fire", "mountain fire"], "JA": ["山火事", "林野火災"],
           "ZH": ["山火", "森林火灾", "林火"]},
    "산사태": {"EN": ["landslide"], "JA": ["土砂崩れ", "地滑り", "山崩れ", "土砂災害"], "ZH": ["山体滑坡", "滑坡", "泥石流"]},
    "주의보": {"EN": ["advisory", "watch", "alert", "warning"], "JA": ["注意報"], "ZH": ["预警", "注意报"]},
    "경보": {"EN": ["warning", "alert"], "JA": ["警報"], "ZH": ["警报", "预警"]},
    "대피": {"EN": ["evacuat", "shelter"], "JA": ["避難"], "ZH": ["避难", "撤离", "疏散", "避险", "转移"]},
}

# 지명 시드에는 옛 한자, 번체, 오기(谷成郡)가 섞여 있다. 양쪽을 한 글자체로 바꿔 견준다
VARIANT_CHARS = str.maketrans("區淸榮荣龜龟實实靈灵濟济寧羅驪蓮蘆德", "区清栄栄亀亀実実霊霊済済宁罗骊莲芦徳")
EN_PROVINCES = {"Gyeongsangbuk": "North Gyeongsang", "Gyeongsangnam": "South Gyeongsang",
                "Chungcheongbuk": "North Chungcheong", "Chungcheongnam": "South Chungcheong",
                "Jeollabuk": "North Jeolla", "Jeollanam": "South Jeolla"}


def norm(s):
    # NFKC : 시드에 섞인 호환용 한자(麟 U+F9F3 등)를 보통 한자로 바꾼다
    return unicodedata.normalize("NFKC", s).translate(VARIANT_CHARS).replace("谷成", "谷城").lower()


def load_prompt_template():
    """운영 프롬프트를 Java 소스에서 그대로 읽는다. 손으로 옮겨 적으면 어긋난다."""
    src = JAVA.read_text(encoding="utf-8")
    m = re.search(r'private String buildPrompt\(.*?return """\n(.*?)""".formatted', src, re.S)
    if not m:
        sys.exit("OpenAiTranslationClient.buildPrompt 를 찾지 못했다")
    return textwrap.dedent(m.group(1))


def build_prompt(template, message, lang):
    return template.replace("%1$s", LANGS[lang]).replace("%2$s", message)


def post(url, headers, body):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    for attempt in range(5):
        req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json; charset=UTF-8", **headers})
        try:
            with urllib.request.urlopen(req, timeout=90) as res:
                return json.load(res)
        except urllib.error.HTTPError as e:
            detail = e.read().decode("utf-8", "replace")[:500]
            if e.code in (401, 403):
                sys.exit(f"인증 실패 {e.code}: {detail}")
            if "insufficient_quota" in detail:
                sys.exit(f"잔액 부족: {detail}")
            if (e.code != 429 and e.code < 500) or attempt == 4:
                raise RuntimeError(f"HTTP {e.code}: {detail}")
        except (OSError, http.client.HTTPException) as e:   # 시간 초과, 연결 끊김 포함
            if attempt == 4:
                raise RuntimeError(str(e))
        time.sleep(2 ** attempt)


def call_openai(model, prompt, key, omit_temperature):
    body = {"model": model, "messages": [{"role": "user", "content": prompt}]}
    if model not in omit_temperature:
        body["temperature"] = 0
    if model != BASELINE:
        body["reasoning_effort"] = "none"   # 기본값 medium 은 출력 요금과 시간이 늘어난다
    url, headers = "https://api.openai.com/v1/chat/completions", {"Authorization": f"Bearer {key}"}
    try:
        res = post(url, headers, body)
    except RuntimeError as e:
        if "temperature" not in str(e) or "temperature" not in body:
            raise
        omit_temperature.add(model)
        del body["temperature"]
        res = post(url, headers, body)
    usage = res.get("usage", {})
    return {"text": (res["choices"][0]["message"]["content"] or "").strip(),
            "input_tokens": usage.get("prompt_tokens", 0), "output_tokens": usage.get("completion_tokens", 0),
            "temperature_omitted": model in omit_temperature}


def call_azure(message, key, region):
    """운영에 지명 주입 같은 전처리가 없으므로 원문을 그대로 보낸다. 용어집과 사전 태그도 쓰지 않는다."""
    url = "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&from=ko" + "".join(
        f"&to={c}" for c in AZURE_CODES.values())
    res = post(url, {"Ocp-Apim-Subscription-Key": key, "Ocp-Apim-Subscription-Region": region}, [{"Text": message}])
    by_code = {t["to"]: t["text"].strip() for t in res[0]["translations"]}
    return {lang: by_code[code] for lang, code in AZURE_CODES.items()}


def check(source, translated, lang, sender_expected):
    """기계로 셀 수 있는 항목. 값이 None 이면 해당 없음."""
    failures = []
    if not translated:
        failures.append("빈 응답")
    if len(translated) > max(60, len(source) * 6):   # 운영의 isSuspiciouslyLong. 운영은 버리고 원문을 보여 준다
        failures.append("길이 초과")
    for label, chars in (("대괄호", "[]"), ("▲△", "▲△")):
        if sum(source.count(c) for c in chars) != sum(translated.count(c) for c in chars):
            failures.append(f"{label} 개수 다름")
    lower = translated.lower()
    terms = {ko: any(v.lower() in lower for v in exp[lang]) for ko, exp in TERMS.items() if ko in source}
    sender = None
    if sender_expected and sender_expected.get(lang):
        inside = re.findall(r"[\[【]([^\[\]【】]+)[\]】]", translated)
        expected = sender_expected[lang] + [EN_PROVINCES[v] for v in sender_expected[lang] if v in EN_PROVINCES]
        sender = bool(inside) and any(norm(v) in norm(inside[-1]) for v in expected)
    return {"hangul": bool(re.search(r"[가-힣ㄱ-ㅎㅏ-ㅣ]", translated)), "failures": failures,
            "terms": terms, "sender": sender}


def read_results(path):
    done = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            r = json.loads(line)
            done[(r["system"], r["id"], r["lang"])] = r
    return done


def estimate(rows, template, model):
    chars = sum(len(r["message"]) for r in rows)
    print(f"표본 {len(rows)}건, 원문 {chars}자, 언어 {len(LANGS)}개")
    total = 0.0
    for m in (BASELINE, model):
        # 토큰은 글자 수 x 0.7, 출력은 원문 글자 수의 1.5배로 넉넉히 잡은 추정
        inp = sum(len(build_prompt(template, r["message"], l)) for r in rows for l in LANGS) * 0.7
        out = chars * len(LANGS) * 1.5
        cost = (inp * PRICES[m][0] + out * PRICES[m][1]) / 1e6
        total += cost
        print(f"  {m:14s} 호출 {len(rows) * len(LANGS):4d}회  약 ${cost:.3f}")
    azure_chars = chars * len(LANGS)
    print(f"  {'Azure F0':14s} {azure_chars}자 (월 무료 200만 자 안). 유료 S1 이면 약 ${azure_chars * AZURE_PRICE / 1e6:.3f}")
    print(f"  합계 약 ${total:.2f}")


def write_reports(rows, systems, results, out_dir):
    stats = {s: {"n": 0, "errors": 0, "hangul": 0, "fail": 0, "term_ok": 0, "term_all": 0,
                 "sender_ok": 0, "sender_all": 0, "in": 0, "out": 0} for s in systems}
    by_lang = {(s, l): [0, 0, 0] for s in systems for l in LANGS}   # 한글 잔존, 용어 불일치, 발신기관 불일치
    blocks = []
    for r in rows:
        cells = []
        for lang in LANGS:
            order = systems[:]
            random.Random(hashlib.sha256(f"{r['id']}{lang}".encode()).digest()).shuffle(order)
            tds = []
            # 한 방식이라도 실패한 칸은 셋 다 세지 않는다. 분모가 달라지면 비교할 수 없다
            complete = all("error" not in results.get((s, r["id"], lang), {"error": 1}) for s in systems)
            for label, s in zip("ABC", order):
                res = results.get((s, r["id"], lang))
                st = stats[s]
                if not res or "error" in res:
                    st["errors"] += 1
                    tds.append(f"<td><b>{label}</b> <i class=sys>{s}</i><br><em>실패: {html.escape((res or {}).get('error', '실행 안 함'))}</em></td>")
                    continue
                c = check(r["message"], res["text"], lang, r.get("senderExpected"))
                st["n"] += 1
                st["in"] += res.get("input_tokens", 0)
                st["out"] += res.get("output_tokens", 0)
                if not complete:
                    tds.append(f"<td><b>{label}</b> <i class=sys>{s}</i><br>{html.escape(res['text'])}</td>")
                    continue
                st["hangul"] += c["hangul"]
                st["fail"] += bool(c["failures"])
                st["term_ok"] += sum(c["terms"].values())
                st["term_all"] += len(c["terms"])
                b = by_lang[(s, lang)]
                b[0] += c["hangul"]
                b[1] += sum(not v for v in c["terms"].values())
                notes = (["한글 잔존"] if c["hangul"] else []) + c["failures"] + \
                        [f"용어 {k}" for k, v in c["terms"].items() if not v]
                if c["sender"] is not None:
                    st["sender_all"] += 1
                    st["sender_ok"] += c["sender"]
                    b[2] += not c["sender"]
                    if not c["sender"]:
                        notes.append("발신기관")
                tds.append(f"<td><b>{label}</b> <i class=sys>{s}</i><br>{html.escape(res['text'])}"
                           f"<br><em>{html.escape(', '.join(notes))}</em></td>")
            cells.append(f"<tr><th>{lang}</th>{''.join(tds)}</tr>")
        blocks.append(f"<h3>#{r['id']} {html.escape(r['type'] or '')}</h3><p>{html.escape(r['message'])}</p>"
                      f"<table>{''.join(cells)}</table>")

    md = ["# 번역 비교 결과(기계 확인)", "",
          "| 항목 | " + " | ".join(systems) + " |", "|---|" + "---|" * len(systems)]
    add = lambda name, f: md.append(f"| {name} | " + " | ".join(f(stats[s], s) for s in systems) + " |")
    add("성공한 번역 수", lambda t, s: f"{t['n']}/{len(rows) * len(LANGS)}")
    add("호출 실패 또는 미실행", lambda t, s: str(t["errors"]))
    add("한글 잔존", lambda t, s: str(t["hangul"]))
    add("형식 실패(빈 응답, 길이, 기호 수)", lambda t, s: str(t["fail"]))
    add("용어 일치", lambda t, s: f"{t['term_ok']}/{t['term_all']}")
    add("발신기관 지명 일치", lambda t, s: f"{t['sender_ok']}/{t['sender_all']}")
    add("누적 요금($)", lambda t, s: "Azure 콘솔 확인" if s == AZURE else
        f"{(t['in'] * PRICES[s][0] + t['out'] * PRICES[s][1]) / 1e6:.3f}")
    md += ["", "## 언어별 (한글 잔존 / 용어 불일치 / 발신기관 불일치)", "",
           "| 언어 | " + " | ".join(systems) + " |", "|---|" + "---|" * len(systems)]
    for l in LANGS:
        md.append(f"| {l} | " + " | ".join("{} / {} / {}".format(*by_lang[(s, l)]) for s in systems) + " |")
    md += ["", "용어와 지명 일치는 문자열 포함 검사다. 불일치가 곧 오역은 아니고, 일치해도 문장이 틀릴 수 있다."]
    (out_dir / "summary.md").write_text("\n".join(md) + "\n", encoding="utf-8")

    (out_dir / "report.html").write_text(
        "<!doctype html><meta charset=utf-8><title>번역 비교</title><style>"
        "p{white-space:pre-wrap}body{font:14px sans-serif;margin:24px}table{border-collapse:collapse;width:100%;table-layout:fixed}"
        "td,th{border:1px solid #ccc;padding:6px;vertical-align:top;white-space:pre-wrap}th{width:36px}"
        "em{color:#c00}.sys{display:none;color:#06c}.show .sys{display:inline}</style>"
        "<label><input type=checkbox onchange=\"document.body.classList.toggle('show',this.checked)\"> "
        "모델 이름 보기(열 순서는 행마다 섞였다)</label>" + "".join(blocks), encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="gpt-6-luna", choices=[m for m in PRICES if m != BASELINE])
    ap.add_argument("--limit", type=int)
    ap.add_argument("--out", default=str(HERE / "results"))
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--skip-azure", action="store_true", help="Azure 키가 없을 때. 나중에 빼고 다시 실행하면 Azure 만 더 부른다")
    args = ap.parse_args()

    rows = json.loads((HERE / "sample.json").read_text(encoding="utf-8"))[: args.limit]
    template = load_prompt_template()
    estimate(rows, template, args.model)
    if args.dry_run:
        return

    ask = lambda name: (os.environ.get(name) or getpass.getpass(f"{name} (입력해도 보이지 않음): ")).strip()
    openai_key = ask("OPENAI_API_KEY")
    if not args.skip_azure:
        azure_key = ask("AZURE_TRANSLATOR_KEY")
        azure_region = (os.environ.get("AZURE_TRANSLATOR_REGION") or input("AZURE_TRANSLATOR_REGION (예: koreacentral): ")).strip()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    log_path = out_dir / "calls.jsonl"
    results = read_results(log_path)
    omit_temperature = set()

    digest = lambda text: hashlib.sha256(text.encode()).hexdigest()[:16]

    def source(system, row, lang):
        return row["message"] if system == AZURE else build_prompt(template, row["message"], lang)

    def ok(system, row, lang):   # 프롬프트나 원문이 바뀐 결과는 다시 부른다
        r = results.get((system, row["id"], lang), {"error": 1})
        return "error" not in r and r.get("input") == digest(source(system, row, lang))

    with log_path.open("a", encoding="utf-8") as log:
        def save(system, row, lang, payload):
            rec = {"system": system, "id": row["id"], "lang": lang, "input": digest(source(system, row, lang)), **payload}
            results[(system, row["id"], lang)] = rec
            log.write(json.dumps(rec, ensure_ascii=False) + "\n")
            log.flush()

        for i, row in enumerate(rows, 1):
            for model in (BASELINE, args.model):
                for lang in LANGS:
                    if ok(model, row, lang):
                        continue
                    try:
                        save(model, row, lang, call_openai(model, build_prompt(template, row["message"], lang),
                                                           openai_key, omit_temperature))
                    except RuntimeError as e:
                        save(model, row, lang, {"error": str(e)})
            if not args.skip_azure and not all(ok(AZURE, row, lang) for lang in LANGS):
                try:
                    for lang, text in call_azure(row["message"], azure_key, azure_region).items():
                        save(AZURE, row, lang, {"text": text})
                except RuntimeError as e:
                    for lang in LANGS:
                        save(AZURE, row, lang, {"error": str(e)})
            print(f"\r{i}/{len(rows)}", end="", flush=True)

    write_reports(rows, [BASELINE, args.model] + ([] if args.skip_azure else [AZURE]), results, out_dir)
    print(f"\n{out_dir / 'summary.md'}\n{out_dir / 'report.html'}")


if __name__ == "__main__":
    main()
