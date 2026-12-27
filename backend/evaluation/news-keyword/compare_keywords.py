#!/usr/bin/env python3
"""기타 사건 뉴스 핵심어 비교: gpt-4o-mini 와 gpt-6-luna. 적절한지는 사람이 results.md 를 읽고 센다.

    python3 compare_keywords.py --dry-run     # 키와 호출 없이 건수와 예상 비용
    python3 compare_keywords.py               # 사건마다 모델당 1회 호출

프롬프트는 NewsKeywordExtractor.java 에서 읽는다. 운영의 NewsKeywordSanitizer 는 거치지 않은 모델 응답이다.
"""
import argparse, getpass, json, os, re, sys, textwrap
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "alert-kind"))
from compare import post, OLD, NEW, PRICES   # noqa: E402

JAVA = HERE.parents[1] / "src/main/java/com/disaster/alert/alertapi/domain/news/service/NewsKeywordExtractor.java"
# NewsKeywordExtractor 의 옵션과 같은 요청을 보낸다
JSON_MODE = {"temperature": 0, "response_format": {"type": "json_object"}}
PARAMS = {OLD: {**JSON_MODE, "max_tokens": 60},
          NEW: {**JSON_MODE, "reasoning_effort": "none", "max_completion_tokens": 60}}


def prompt(instructions, bodies):
    return instructions + "".join(f"- {' '.join(b.split())}\n" for b in list(dict.fromkeys(bodies))[:3])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    block = re.search(r'INSTRUCTIONS = """\n(.*?)""";', JAVA.read_text(encoding="utf-8"), re.S)
    instructions = textwrap.dedent(block.group(1))
    rows = json.loads((HERE / "sample.json").read_text(encoding="utf-8"))
    chars = sum(len(prompt(instructions, r["bodies"])) for r in rows)
    cost = sum((chars * 0.7 * pin + len(rows) * 60 * pout) / 1e6 for pin, pout in PRICES.values())
    print(f"사건 {len(rows)}건, 호출 {len(rows) * len(PRICES)}회, 약 ${cost:.3f}")
    if args.dry_run:
        return
    key = (os.environ.get("OPENAI_API_KEY") or getpass.getpass("OPENAI_API_KEY (입력해도 보이지 않음): ")).strip()

    md = [f"| 사건 | 본문 | {OLD} | {NEW} |", "|---|---|---|---|"]
    for row in rows:
        answers = []
        for model in PRICES:
            res = post({"model": model, **PARAMS[model],
                        "messages": [{"role": "user", "content": prompt(instructions, row["bodies"])}]}, key)
            answers.append(" ".join((res["choices"][0]["message"]["content"] or "").split()))
        body = " / ".join(" ".join(b.split()) for b in row["bodies"])
        md.append("| " + " | ".join(s.replace("|", "/") for s in [str(row["id"]), body, *answers]) + " |")
    (HERE / "results.md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print(f"보고서: {HERE / 'results.md'}")


if __name__ == "__main__":
    main()
