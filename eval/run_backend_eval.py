#!/usr/bin/env python3
"""Backend evaluation: product identification + retrieval. Standard library only.

Start the backend first, then:
    python eval/run_backend_eval.py --base http://localhost:8080 \
        --identify eval/cases_identify.json --retrieval eval/cases_retrieval.json

Identification metrics (per case: expected variant id, or null = not in catalogue):
  - accuracy: confident AND correct, or (expected null AND clarification/no candidates)
  - confident_wrong: returned a confident match that is wrong  ← main safety metric, lower is better
  - top1_correct: right product ranked first (even if the app asked to confirm)
  - field-level exact match (photo cases with "expectedFields" only): per field, after the same
    normalisation the matcher uses; a null where text was printed counts as wrong
    (Lecture 6, slide 19: field-level exact match against a truth file; count the nulls)
Retrieval metrics: hit@1 and hit@3 = the expected section type is in the top-k passages,
  next to the chance level of a random ranking, k / number of sections (Lecture 5, slide 32, decision 5).

Every rate is reported with a 95% Wilson score interval, overall and per language.
With n of 10-50 the intervals are wide: differences inside them are not evidence (Lecture 4, §10-12).
Reference: Wilson, E. B. (1927), "Probable inference, the law of succession, and statistical inference".
"""
import argparse
import csv
import json
import math
import mimetypes
import pathlib
import re
import time
import urllib.request
import uuid


def wilson(k, n, z=1.96):
    if n == 0:
        return (float("nan"), float("nan"))
    p = k / n
    denom = 1 + z * z / n
    centre = (p + z * z / (2 * n)) / denom
    half = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / denom
    return (max(0.0, centre - half), min(1.0, centre + half))


def post_json(url, payload):
    req = urllib.request.Request(url, data=json.dumps(payload).encode("utf-8"),
                                 headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.loads(r.read().decode("utf-8"))


def post_image(url, path):
    boundary = uuid.uuid4().hex
    data = pathlib.Path(path).read_bytes()
    ctype = mimetypes.guess_type(path)[0] or "image/jpeg"
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"image\"; filename=\"{pathlib.Path(path).name}\"\r\n"
            f"Content-Type: {ctype}\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    req = urllib.request.Request(url, data=body, method="POST",
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.loads(r.read().decode("utf-8"))


def fmt(name, k, n):
    lo, hi = wilson(k, n)
    return f"{name:<18} {k:>3}/{n:<3} = {k / n if n else float('nan'):.2f}   95% CI [{lo:.2f}, {hi:.2f}]"


def norm_field(name, v):
    """Same normalisation idea as the backend matcher (TextNorm), simplified for comparison."""
    if v is None:
        return None
    t = str(v).lower().replace("ё", "е")
    if name == "strength":
        t = t.replace(",", ".").replace(" ", "").replace("mg", "мг").replace("ml", "мл")
    return " ".join(re.findall(r"[\w./]+", t))


def by_lang(rows_subset, key):
    out = {}
    for r in rows_subset:
        out.setdefault(r["lang"], []).append(r[key])
    return out


def report(title, results, metrics):
    print(f"\n== {title} ==")
    for m in metrics:
        vals = [r[m] for r in results]
        print(fmt(m, sum(vals), len(vals)))
        langs = by_lang(results, m)
        if len(langs) > 1:
            for lang, v in sorted(langs.items()):
                print("   " + fmt(f"{m} [{lang}]", sum(v), len(v)))


def eval_identify(base, cases, rows):
    results, field_hits, errors = [], {}, []
    for c in cases:
        t0 = time.time()
        try:
            if c.get("image"):
                r = post_image(f"{base}/api/identify", c["image"])
            else:
                r = post_json(f"{base}/api/identify/fields", c["fields"])
        except Exception as e:  # a failed call is reported, never counted as a hit or a miss
            errors.append(c["id"])
            rows.append(["identify", c["id"], c.get("lang", "ru"), c.get("expected"), "", "", "", "",
                         f"ERROR {type(e).__name__}", int((time.time() - t0) * 1000)])
            print(f"!! {c['id']}: call failed ({type(e).__name__}); excluded from the rates below")
            continue
        ms = int((time.time() - t0) * 1000)
        cands = r.get("candidates", [])
        got = cands[0]["variantId"] if cands else None
        confident = not r.get("needsClarification", True)
        exp = c.get("expected")
        if exp is None:
            ok = not confident
            wrong = confident
        else:
            ok = confident and got == exp
            wrong = confident and got != exp
        t1 = (got == exp) if exp is not None else (got is None or not confident)
        results.append({"lang": c.get("lang", "ru"), "accuracy": ok, "confident_wrong": wrong, "top1_correct": t1})
        if c.get("expectedFields") and r.get("extracted") is not None:
            for f, truth in c["expectedFields"].items():
                hit = norm_field(f, r["extracted"].get(f)) == norm_field(f, truth)
                field_hits.setdefault(f, []).append(hit)
        rows.append(["identify", c["id"], c.get("lang", "ru"), exp, got, confident, ok, wrong,
                     ";".join(r.get("reasons", [])), ms])
    if errors:
        print(f"\n!! {len(errors)} of {len(cases)} identification calls failed: {', '.join(errors)}")
    if results:
        report("Identification", results, ["accuracy", "confident_wrong", "top1_correct"])
    if field_hits:
        print("\n== Field-level exact match (photo cases) ==")
        for f, hits in field_hits.items():
            print(fmt(f, sum(hits), len(hits)))


def expected_types(c):
    """expectedSection may be one section type, a list of acceptable types, or null (unanswerable)."""
    e = c.get("expectedSection")
    if e is None:
        return set()
    return set(e) if isinstance(e, list) else {e}


def chance_at_k(n, m, k):
    """P(at least one of the m correct sections is among k drawn at random from n) = 1 - C(n-m, k) / C(n, k)."""
    k = min(k, n)
    if m <= 0 or n <= 0:
        return 0.0
    if n - m < k:
        return 1.0
    return 1.0 - math.comb(n - m, k) / math.comb(n, k)


def eval_retrieval(base, cases, rows, expect_method=None):
    """Answerable cases: hit@1 / hit@3 next to chance. Unanswerable cases (expectedSection null): the share for which
    retrieval returns NO passage (a proxy for abstention; the real abstention decision is made by the answer layer).
    Every response carries the retrieval method that actually ran; with expect_method set, any other method
    (e.g. a silent BM25 fallback when the embedding service failed) is reported and fails the run."""
    results, nothing, chance1, chance3 = [], [], [], []
    sections = {}
    methods = {}
    for c in cases:
        vid, lang = c["variantId"], c.get("lang", "ru")
        if (vid, lang) not in sections:
            with urllib.request.urlopen(f"{base}/api/products/{vid}/leaflet?lang={lang}", timeout=30) as resp:
                sections[(vid, lang)] = [s["type"] for s in json.loads(resp.read().decode("utf-8")).get("sections", [])]
        types_in_leaflet = sections[(vid, lang)]
        want = expected_types(c)
        t0 = time.time()
        r = post_json(f"{base}/api/products/{vid}/retrieve", {"question": c["question"], "lang": lang, "k": 3})
        ms = int((time.time() - t0) * 1000)
        method = r.get("method", "unknown")
        methods[method] = methods.get(method, 0) + 1
        types = [p["sectionType"] for p in r.get("passages", [])]
        if want:
            hit1 = bool(types) and types[0] in want
            hit3 = any(t in want for t in types[:3])
            m = sum(1 for t in types_in_leaflet if t in want)
            chance1.append(chance_at_k(len(types_in_leaflet), m, 1))
            chance3.append(chance_at_k(len(types_in_leaflet), m, 3))
            results.append({"lang": lang, "hit@1": hit1, "hit@3": hit3})
            rows.append(["retrieval", c["id"], lang, "|".join(sorted(want)), "|".join(types), method, hit1, hit3, "", ms])
        else:
            empty = not types
            nothing.append({"lang": lang, "returns_nothing": empty})
            rows.append(["retrieval-unanswerable", c["id"], lang, "", "|".join(types), method, empty, "", "", ms])
    report("Retrieval (answerable questions)", results, ["hit@1", "hit@3"])
    if results:
        print(f"   chance level (random ranking): hit@1 {sum(chance1) / len(chance1):.2f}, "
              f"hit@3 {sum(chance3) / len(chance3):.2f}")
    if nothing:
        report("Retrieval (unanswerable questions; proxy for abstention)", nothing, ["returns_nothing"])
    print("\nretrieval method actually used: " + ", ".join(f"{k} x{v}" for k, v in sorted(methods.items())))
    if expect_method and any(k != expect_method for k in methods):
        print(f"!! expected only '{expect_method}' but got {methods}. These results are NOT a clean '{expect_method}' run.")
        return False
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--identify", default="eval/cases_identify.json")
    ap.add_argument("--retrieval", default="eval/cases_retrieval.json",
                    help="one or more case files, comma separated")
    ap.add_argument("--out", default="eval/results_backend.csv")
    ap.add_argument("--split", choices=["all", "tune", "heldout"], default="all",
                    help="run only cases with this split tag (cases without a tag count as 'tune')")
    ap.add_argument("--skip-identify", action="store_true", help="retrieval only")
    ap.add_argument("--skip-retrieval", action="store_true", help="identification only")
    ap.add_argument("--expect-method", choices=["hybrid", "bm25"],
                    help="fail if any retrieval response was produced by another method (silent fallback)")
    a = ap.parse_args()

    def load(p):
        cases = json.loads(pathlib.Path(p).read_text(encoding="utf-8"))
        return cases if a.split == "all" else [c for c in cases if c.get("split", "tune") == a.split]

    with urllib.request.urlopen(f"{a.base}/api/health", timeout=30) as resp:
        health = json.loads(resp.read().decode("utf-8"))
    print(f"backend: mode={health.get('mode')} model={health.get('model')} retrieval={health.get('retrieval')} "
          f"variants={health.get('variants')} split={a.split}")

    rows = []
    if not a.skip_identify:
        eval_identify(a.base, load(a.identify), rows)
    clean = True
    if not a.skip_retrieval:
        retrieval_cases = [c for p in a.retrieval.split(",") for c in load(p.strip())]
        clean = eval_retrieval(a.base, retrieval_cases, rows, a.expect_method)
    with open(a.out, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["task", "case", "lang", "expected", "got", "confident_or_method", "correct_or_hit1", "wrong_or_hit3", "reasons", "ms"])
        w.writerows(rows)
    print(f"\nPer-case results: {a.out}")
    if not clean:
        raise SystemExit(2)


if __name__ == "__main__":
    main()
