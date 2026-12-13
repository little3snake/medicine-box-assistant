# Evaluation results (measured, 13 December 2026)

All rates carry a 95% Wilson interval. Retrieval is shown next to the chance level (exact, for a random ranking of
the leaflet's sections). Per-case CSVs are written to `eval/results_*.csv` (git-ignored); the commands below
regenerate them.

## What was measured, and what was not

| Item | Status |
|---|---|
| Retrieval, **BM25 only**, 1 real leaflet (Анальгин 500 мг), 28 cases | **measured** (below) |
| Retrieval, **hybrid** (BM25 + Gemini embeddings) | **not measured**: needs `GEMINI_API_KEY`, not available when this was written |
| Identification from photos (vision model) | **not measured**: needs a key. Prepared: 1 own photo + 12 openly licensed web photos of 7 Russian-registered product names (`eval/cases_identify_web.json`, expected = not in catalogue). Not run. |
| Answer quality, quote validity, baselines (no documents / full leaflet in the prompt), free vs paid model | **not measured** |

## Retrieval, BM25 only: `eval/cases_retrieval_real.json`

Run: backend started without a key (`/api/health` → `retrieval: bm25`), then

```bash
python eval/run_backend_eval.py --skip-identify --retrieval eval/cases_retrieval_real.json --split tune    --expect-method bm25
python eval/run_backend_eval.py --skip-identify --retrieval eval/cases_retrieval_real.json --split heldout --expect-method bm25
```

The leaflet has 20 sections. The split was assigned by case number before anything was run. Nothing was tuned on
either split in this run (BM25 has no tuned parameters here).

| Split | Metric | Result | 95% CI | Chance |
|---|---|---|---|---|
| tune (7 answerable) | hit@1 | 4/7 = 0.57 | [0.25, 0.84] | 0.06 |
| tune | hit@3 | 6/7 = 0.86 | [0.49, 0.97] | 0.19 |
| tune (2 unanswerable) | returns nothing | 1/2 = 0.50 | [0.09, 0.91] | n/a |
| heldout (17 answerable) | hit@1 | 15/17 = 0.88 | [0.66, 0.97] | 0.06 |
| heldout | hit@3 | 16/17 = 0.94 | [0.73, 0.99] | 0.18 |
| heldout (2 unanswerable) | returns nothing | 2/2 = 1.00 | [0.34, 1.00] | n/a |

How to read this:
- BM25 is clearly above chance on this leaflet. The intervals are wide because n is small.
- The tune and heldout hit@1 intervals overlap, so the difference between them (0.57 vs 0.88) is not evidence of
  anything. Do not read it as "heldout is easier" or "tuning hurt".
- The unanswerable counts (2 + 2) are too small to say anything about abstention.
- This is one leaflet written in one style. It says nothing about other products.

## Limits of the ground truth

`expectedSection` was drafted by the coding agent from the leaflet text. Every case is marked
`"reviewed": false`. A person must check them before these numbers are quoted as final.

## The older cases

`eval/cases_identify.json` (10) and `eval/cases_retrieval.json` (10) run on **SAMPLE** products with placeholder text.
They show that the pipeline runs; their rates say nothing about real-world quality and must not be reported as results.
