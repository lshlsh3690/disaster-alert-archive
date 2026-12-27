#!/usr/bin/env python3
"""재난문자 사건/비사건 분류 비교: 저장된 분류, 사람 라벨, gpt-4o-mini, gpt-6-luna.

    python3 compare.py --dry-run     # 키와 호출 없이 건수와 예상 비용
    python3 compare.py --limit 3     # 셋마다 3건만 먼저
    python3 compare.py               # 전체. 이미 성공한 호출은 다시 하지 않는다

DB 에는 접속하지 않고 아무것도 저장하지 않는다. 키는 환경변수가 없으면 화면에 보이지 않게 입력받고
어느 파일에도 쓰지 않는다. 표준 라이브러리만 쓴다.
"""
import argparse, collections, getpass, hashlib, http.client, json, os, re, sys, time
import urllib.error, urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROMPT_DIR = HERE.parents[1] / "src/main/resources/alert-kind"
DATASETS = HERE.parent / "datasets"
LABEL_SETS = {"val": "alert-kind-val-labels.json", "test": "alert-kind-test-labels.json",
              "r": "alert-kind-r-labels.json"}
RECHECK = "alert-kind-recheck-labels.json"
OLD, NEW = "gpt-4o-mini", "gpt-6-luna"
# 100만 토큰당 달러(입력, 출력). specs/judge-candidate-selection/candidate-selection.md 기준
PRICES = {OLD: (0.15, 0.60), NEW: (0.10, 0.50)}
# AlertKindClassifier.OPTIONS 와 같은 요청을 보낸다
PARAMS = {OLD: {"temperature": 0}, NEW: {"temperature": 0, "reasoning_effort": "none", "max_completion_tokens": 100}}
HUMAN = {"사건": "INCIDENT", "특보": "ADVISORY", "안내": "ADVISORY", "비사건": "ADVISORY"}


def user_text(disaster_type, message):
    # AlertKindClassifier.userText 와 같다. Java 의 \s 와 trim 은 ASCII 범위만 본다
    flat = re.sub(r"\s+", " ", message, flags=re.ASCII).strip("".join(map(chr, range(33))))
    return f"[유형:{disaster_type if disaster_type is not None else 'null'}] {flat}"


def base_messages():
    messages = [{"role": "system", "content": (PROMPT_DIR / "system-prompt.txt").read_text(encoding="utf-8")}]
    for shot in json.loads((PROMPT_DIR / "shots.json").read_text(encoding="utf-8")):
        messages += [{"role": "user", "content": user_text(shot["type"], shot["message"])},
                     {"role": "assistant", "content": shot["answer"]}]
    return messages


def to_kind(answer):   # AlertKind.fromModelAnswer
    a = (answer or "").strip().upper()
    return "INCIDENT" if a in ("INCIDENT", "MISSING_PERSON") else "ADVISORY" if a == "ADVISORY" else None


def load_rows(sample_path, limit):
    """[{set, id, type, message, truth}] 를 돌려준다. truth 는 저장 분류(stored) 또는 사람 라벨이다."""
    read = lambda name: json.loads((DATASETS / name).read_text(encoding="utf-8"))
    recheck = {r["id"]: r["label"] for r in read(RECHECK)}
    if not sample_path.exists():
        raise SystemExit(f"{sample_path} 이 없다. README 의 표본 만들기를 먼저 한다")
    exported = json.loads(sample_path.read_text(encoding="utf-8"))
    by_id = {r["id"]: r for r in exported}
    sets = {"stored": [(r, r["stored"]) for r in exported if r["sampled"]]}
    for name, file in LABEL_SETS.items():
        rows = []
        for label in read(file):
            truth = HUMAN.get(recheck.get(label["id"], label["label"]))   # UNSURE 는 뺀다
            source = label if "message" in label else by_id.get(label["id"])
            if truth and source:
                rows.append((source, truth))
            elif truth:
                print(f"주의: {name} 의 {label['id']} 은 본문이 없어 뺀다")
        sets[name] = rows
    return [{"set": name, "id": r["id"], "type": r["type"], "message": r["message"] or "", "truth": truth}
            for name, rows in sets.items() for r, truth in rows[:limit]]


def post(body, key):
    req = urllib.request.Request("https://api.openai.com/v1/chat/completions",
                                 data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
                                 headers={"Content-Type": "application/json", "Authorization": f"Bearer {key}"})
    for attempt in range(5):
        try:
            with urllib.request.urlopen(req, timeout=90) as res:
                return json.load(res)
        except urllib.error.HTTPError as e:
            detail = e.read().decode("utf-8", "replace")[:500]
            if e.code in (401, 403) or "insufficient_quota" in detail:
                raise SystemExit(f"중단 {e.code}: {detail}")
            if (e.code != 429 and e.code < 500) or attempt == 4:
                raise RuntimeError(f"HTTP {e.code}: {detail}")
        except (OSError, http.client.HTTPException) as e:
            if attempt == 4:
                raise RuntimeError(str(e))
        time.sleep(2 ** attempt)


def estimate(rows, base):
    base_chars = sum(len(m["content"]) for m in base)
    chars = sum(base_chars + len(user_text(r["type"], r["message"])) for r in rows)
    print("표본:", ", ".join(f"{k} {v}건" for k, v in collections.Counter(r["set"] for r in rows).items()))
    total = 0.0
    for model, (pin, pout) in PRICES.items():
        # 토큰은 글자 수 x 0.7, 출력은 호출당 5토큰. 캐시 할인은 뺀 넉넉한 추정
        cost = (chars * 0.7 * pin + len(rows) * 5 * pout) / 1e6
        total += cost
        print(f"  {model:12s} 호출 {len(rows)}회  약 ${cost:.3f}")
    print(f"  합계 약 ${total:.2f}")


def write_report(rows, answers, path):
    md = ["# 사건/비사건 분류 비교", "",
          "`stored` 의 기준은 DB 에 저장된 분류(정답이 아니다), 나머지 셋의 기준은 사람 라벨이다.", "",
          "| 셋 | 모델 | 비교한 건수 | 기준과 다름 | 사건→비사건 | 비사건→사건 | 분류 실패 | 호출 실패 |",
          "|---|---|---|---|---|---|---|---|"]
    diffs = []
    # 두 모델이 모두 답을 받은 행만 센다. 분모가 다르면 비교할 수 없다
    done = [r for r in rows if all((r["set"], r["id"], m) in answers for m in PRICES)]
    for name in dict.fromkeys(r["set"] for r in rows):
        group = [r for r in done if r["set"] == name]
        failed_calls = sum(r["set"] == name for r in rows) - len(group)
        for model in PRICES:
            pairs = [(r["truth"], to_kind(answers[(name, r["id"], model)]["text"])) for r in group]
            count = collections.Counter(pairs)
            md.append(f"| {name} | {model} | {len(group)} | {sum(t != p and p is not None for t, p in pairs)} | "
                      f"{count[('INCIDENT', 'ADVISORY')]} | {count[('ADVISORY', 'INCIDENT')]} | "
                      f"{sum(p is None for _, p in pairs)} | {failed_calls} |")
        for r in group:
            old, new = (to_kind(answers[(name, r["id"], m)]["text"]) for m in PRICES)
            if new != r["truth"] or old != new:
                diffs.append(f"| {name} | {r['id']} | {r['type']} | {r['truth']} | {old} | {new} | "
                             f"{' '.join(r['message'].split()).replace('|', '/')} |")
    md += ["", f"## 갈린 문자 ({NEW} 가 기준과 다르거나 두 모델이 서로 다른 것)", "",
           f"| 셋 | id | 유형 | 기준 | {OLD} | {NEW} | 본문 |", "|---|---|---|---|---|---|---|"] + diffs
    path.write_text("\n".join(md) + "\n", encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sample", default=str(HERE / "sample.json"))
    ap.add_argument("--out", default=str(HERE / "results"))
    ap.add_argument("--limit", type=int, help="셋마다 앞에서 N건")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    base = base_messages()
    rows = load_rows(Path(args.sample), args.limit)
    estimate(rows, base)
    if args.dry_run:
        return
    key = (os.environ.get("OPENAI_API_KEY") or getpass.getpass("OPENAI_API_KEY (입력해도 보이지 않음): ")).strip()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    log_path = out_dir / "calls.jsonl"
    done = {}   # 요청 내용의 해시 -> 응답. 프롬프트, 모델, 옵션, 원문이 바뀌면 다시 부른다
    if log_path.exists():
        for line in log_path.read_text(encoding="utf-8").splitlines():
            r = json.loads(line)
            done[r["request"]] = r

    def body(row, model):
        return {"model": model, **PARAMS[model],
                "messages": base + [{"role": "user", "content": user_text(row["type"], row["message"])}]}

    digest = lambda b: hashlib.sha256(json.dumps(b, sort_keys=True, ensure_ascii=False).encode()).hexdigest()
    todo = {}
    for row in rows:
        for model in PRICES:
            b = body(row, model)
            if digest(b) not in done:
                todo[digest(b)] = b

    with log_path.open("a", encoding="utf-8") as log, ThreadPoolExecutor(4) as pool:
        futures = {pool.submit(post, b, key): h for h, b in todo.items()}
        for f in as_completed(futures):
            try:
                res = f.result()
            except RuntimeError as e:
                print("호출 실패:", e, file=sys.stderr)
                continue
            usage = res.get("usage", {})
            rec = {"request": futures[f], "text": res["choices"][0]["message"]["content"],
                   "input_tokens": usage.get("prompt_tokens", 0), "output_tokens": usage.get("completion_tokens", 0)}
            done[rec["request"]] = rec
            log.write(json.dumps(rec, ensure_ascii=False) + "\n")
            log.flush()

    answers = {(r["set"], r["id"], m): done[digest(body(r, m))] for r in rows for m in PRICES
               if digest(body(r, m)) in done}
    write_report(rows, answers, out_dir / "summary.md")
    spent = sum((a["input_tokens"] * PRICES[m][0] + a["output_tokens"] * PRICES[m][1]) / 1e6
                for (_, _, m), a in answers.items())
    print(f"보고서: {out_dir / 'summary.md'}\n누적 요금(캐시 할인 제외): ${spent:.3f}")


if __name__ == "__main__":
    main()
