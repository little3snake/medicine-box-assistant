# Evaluation results (measured, 13 December 2026)

All rates carry a 95% Wilson interval. Retrieval is shown next to the chance level (exact, for a random ranking of
the leaflet's sections). Per-case CSVs are written to `eval/results_*.csv` (git-ignored); the commands below
regenerate them.

## What was measured, and what was not

| Item | Status |
|---|---|
| Retrieval, **BM25 only**, 1 real leaflet (Анальгин 500 мг), 28 cases | **measured** (below) |
| Retrieval, **hybrid** (BM25 + Gemini embeddings), same 28 cases | **measured** (below), live API, 28/28 responses used `hybrid` |
| Identification from photos (vision model) | **measured, 13 photos, 0 failed calls** (below), model `gemini-3.1-flash-lite`. Only **1 of 13** photos is of a product that is in the catalogue; the other 12 test "no wrong match when the product is absent". |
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

## Retrieval, hybrid (BM25 + `gemini-embedding-001`, RRF): same cases, live API

Run with a key in `.env` (`/api/health` → `retrieval: hybrid`), `--expect-method hybrid`; all 9 + 19 responses used
`hybrid`, no silent fallback. `MEDBOX_DENSE_FLOOR` was left at the untuned starting value 0.5. Nothing was tuned.

| Split | Metric | BM25 | Hybrid | Hybrid 95% CI |
|---|---|---|---|---|
| tune (7 answerable) | hit@1 | 4/7 = 0.57 | 6/7 = 0.86 | [0.49, 0.97] |
| tune | hit@3 | 6/7 = 0.86 | 7/7 = 1.00 | [0.65, 1.00] |
| tune (2 unanswerable) | returns nothing | 1/2 | **0/2** | [0.00, 0.66] |
| heldout (17 answerable) | hit@1 | 15/17 = 0.88 | 15/17 = 0.88 | [0.66, 0.97] |
| heldout | hit@3 | 16/17 = 0.94 | 16/17 = 0.94 | [0.73, 0.99] |
| heldout (2 unanswerable) | returns nothing | 2/2 | **0/2** | [0.00, 0.66] |

Chance level (random ranking of the 20 sections): hit@1 0.06, hit@3 0.18 to 0.19.

How to read this (AGENTS.md: no claim inside the interval):
- **No demonstrated improvement.** On heldout, hybrid and BM25 are identical (15/17 and 16/17). On tune, hybrid is higher
  (6/7 vs 4/7) but the intervals overlap widely at n = 7, so this is not evidence of an improvement.
- **Abstention got worse in this sample.** BM25 returned nothing for 3 of the 4 unanswerable questions; hybrid returned
  something for all 4 (0/4). Likely reason (a hypothesis; the cosine scores were not inspected): a dense match is
  accepted when cosine >= 0.5, and same-domain Russian text probably scores above 0.5 for almost any question, so the floor
  rarely abstains. n = 4 is far too small for a rate. The floor is a known untuned parameter; it should be raised using the 'tune'
  split only, and the heldout split re-run once afterwards.
- Downstream, abstention also depends on the answer step and the verbatim quote check, which were not measured here.

## Photo identification: `eval/cases_identify_web.json`, live vision model

Run (backend with a key, `/api/health` → `model: gemini-3.1-flash-lite`), one request at a time, tune before heldout,
nothing tuned in between:

```bash
python3 -u eval/run_backend_eval.py --identify eval/cases_identify_web.json --skip-retrieval --split tune    --out eval/results_id_tune.csv
python3 -u eval/run_backend_eval.py --identify eval/cases_identify_web.json --skip-retrieval --split heldout --out eval/results_id_heldout.csv
```

| Split | n | accuracy | confident wrong match | name read exactly |
|---|---|---|---|---|
| tune | 4 | 4/4 [0.51, 1.00] | 0/4 [0.00, 0.49] | 4/4 |
| heldout | 9 | 9/9 [0.70, 1.00] | 0/9 [0.00, 0.30] | 9/9 |

Strength 10/10 and manufacturer 6/6 exact where the case has that field. All intervals are 95% Wilson.

**Model used.** The repo default `gemini-3.6-flash` hit its free-tier quota (HTTP 429), timeouts and 503s, and
`gemini-2.5-flash` answered 404 on this key. The run above used `gemini-3.1-flash-lite` (free mode,
`GEMINI_MODEL_FREE`). Earlier calls on `gemini-3.6-flash` failed and are not part of these numbers. This is not a
model comparison: no second model was run on the same cases.

How to read this, honestly:
- **This is a weak test.** 12 of 13 photos show products that are *not* in the catalogue (expected = no match), because
  the catalogue holds one real product. "Accuracy" there means the system produced no candidate. It shows the vision model
  reads names/strengths well on clean photos and the matcher does not invent a match; it does **not** show that the
  system picks the right product among look-alikes (dose, form, manufacturer discrimination is untested on real data).
- Only one in-catalogue photo (`own-analgin-01`, own photo) was matched correctly: 1 sample, no rate can be claimed.
- Web photos are clean and mostly Russian-registered packs; real phone photos are harder.
- Ground truth was drafted by the coding agent and is unreviewed (`"reviewed": false`).

## Limits of the ground truth

`expectedSection` was drafted by the coding agent from the leaflet text. Every case is marked
`"reviewed": false`. A person must check them before these numbers are quoted as final.

## The older cases

`eval/cases_identify.json` (10) and `eval/cases_retrieval.json` (10) run on **SAMPLE** products with placeholder text.
They show that the pipeline runs; their rates say nothing about real-world quality and must not be reported as results.
