# Medicine Box Assistant

AI search for official medicine leaflets in Kazakhstan. CSS4007 Artificial Intelligence, final project.
Team: Subbotina Tatiana, Angelina Ivleva.

**Languages (updated 9 December 2026):** Russian for the current release. English is planned for a later stage and is not implemented yet. Kazakh localization is out of scope. Current answers, leaflets and evaluation use Russian.

You photograph a medicine package. The app identifies the **exact** product (name, strength, dosage form, manufacturer), shows a readable card built from the official leaflet, and answers questions using only verbatim, cited passages from that product's leaflet. Not medical advice; intended for adults.

> **Status at code freeze (13 Dec) — read this first.**
> - The catalogue has **6 variants: 1 real** (Анальгин 500 мг, Борисовский ЗМП) and **5 fictional** ones marked `"sample": true`. The proposal promised 40+ products and 40 photos; **that was not reached.** There is 1 own photo, plus 12 openly licensed Wikimedia Commons photos of 7 Russian-registered product names used as "not in catalogue" test inputs (`eval/photos_web/ATTRIBUTION.md`). Photo identification on these 13 photos was run once with `gemini-3.1-flash-lite` (13/13 with no wrong match, but 12 of 13 are "not in catalogue" cases, so it is a weak test; details and caveats in `eval/RESULTS.md`).
> - The app refuses medical answers for sample variants by design.
> - BM25 and hybrid retrieval were measured on the same 28 cases from one real leaflet. On the 17 answerable held-out cases, both reached hit@3 of 16/17. The labels await human review. Answer quality and baseline comparisons remain unmeasured. See [evaluation results](eval/RESULTS.md).

In Russian chat, local rules and Gemini check whether the conversation needs urgent guidance or clarification before searching the indications index. Search checks the selected cabinets first and the catalogue second. It uses direct text matches and can ask the product-specific RAG endpoint for supporting evidence. The app accepts model evidence only when the quotation belongs to the indexed indications for that package. Results show leaflet sources. [Android test report](docs/TEST_REPORT_RU.md)
> - The proposal promised Russian and Kazakh. The 9 Dec decision narrowed the release to Russian; English is a later stage and is not implemented. See DECISIONS.md.

## Repository layout
| Path | What |
|---|---|
| `backend/` | Spring Boot API: catalogue, vision identification, product matching, BM25 retrieval |
| `android/` | Android app (Kotlin, Compose), see its own section below |
| `data/` | `catalogue.json` + `leaflets/<variant-id>/<lang>.json` |
| `tools/ingest_leaflet.py` | Converts a leaflet copied as plain text into section JSON (verbatim) |
| `eval/` | Evaluation cases and runners |
| `agent-logs/` | Key sessions with our coding agents |
| `PLAN.md`, `AGENTS.md` (+ `CLAUDE.md`), `DECISIONS.md` | Plan, agent instructions, decisions |
| `docs/RESEARCH.md` | Existing solutions and the official leaflet format |
| `tools/check_secrets.py` | Secret scan, also the git pre-commit hook |

## Backend: run from a clean machine
Requirements: a **Java 21 JDK** (a JRE is not enough: `javac` must exist), **Maven 3.9+**, Python 3.10+ (only for tools and eval).

```bash
git clone <repo-url> && cd <repo>
python tools/check_secrets.py --install-hook   # once per clone
cd backend
export GEMINI_API_KEY=...        # Windows PowerShell: $env:GEMINI_API_KEY="..."
mvn test                         # unit tests, no network and no key needed
mvn spring-boot:run              # http://localhost:8080
```
The key may also be put in a git-ignored `.env` (`.env.example` shows the format).
Without `GEMINI_API_KEY`: photo identification returns 503 with a hint, retrieval falls back to BM25, everything else works.
Every model call is logged under `backend/logs/` (`vision.jsonl`, `embedding-calls.jsonl`): model, latency, tokens, parsed result; never the key and never the user's question text.

### Configuration (environment variables)
| Variable | Default | Meaning |
|---|---|---|
| `GEMINI_API_KEY` | none | Gemini Developer API key. Never commit it. |
| `MEDBOX_MODE` | `free` | `free` or `paid`. Server-side only; there is no per-request override, so a client cannot spend the paid budget. |
| `GEMINI_MODEL_FREE` | `gemini-3.6-flash` | Model id used in `free` mode. |
| `GEMINI_MODEL_PAID` | none | Model id for `paid` mode. Paid mode refuses to start without it. |
| `GEMINI_MODEL` | from mode | Explicit override of the model id. |
| `MEDBOX_RETRIEVAL` | `hybrid` | `hybrid` (needs a key) or `bm25`. `/api/health` shows the effective method. |
| `GEMINI_EMBEDDING_MODEL` | `gemini-embedding-001` | `gemini-embedding-2` is rejected (needs text prefixes, not implemented). |
| `GEMINI_EMBEDDING_DIMENSIONS` | `768` | Embedding size, normalised by us. |
| `MEDBOX_DENSE_FLOOR` | `0.5` | Minimum cosine for a dense-only hit. **Untuned** starting value. |
| `MEDBOX_CACHE_DIR` | `cache` | On-disk cache of leaflet embeddings (git-ignored). |

### API
| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | Status, number of variants, whether vision is configured |
| GET | `/api/products?q=` | List / search products (manual choice) |
| GET | `/api/products/{id}` | One product + available leaflet languages |
| GET | `/api/products/{id}/leaflet?lang=ru` | All leaflet sections, verbatim |
| POST | `/api/identify` | multipart `image` → vision model → match result |
| POST | `/api/identify/fields` | JSON `{name, strength, form, manufacturer}` → match result (user corrections, evaluation) |
| POST | `/api/products/{id}/retrieve` | `{question, lang, k}` → top-k passages from this product's leaflet only, plus `method` (`hybrid` or `bm25`) |
| GET | `/api/indications-index.json` | Indications by package ID, with passage IDs and leaflet sources |
| POST | `/api/symptom-triage` | `{question}` → `URGENT`, `CLARIFY` or `CONTINUE` |

`/api/health` returns `status`, `variants`, `visionConfigured`, and (additive) `mode`, `model`, `retrieval`.
The answer endpoints (`/ask`, `/card`) are documented in PLAN.md §5 and `docs/android-setup.md`.

Match result: `{extracted, normalized, candidates:[{variantId, label, score, breakdown}], needsClarification, reasons}`.
`needsClarification=true` means the app must ask the user to confirm (reasons: `LOW_SCORE`, `AMBIGUOUS`, `STRENGTH_NOT_READ`, `STRENGTH_MISMATCH`, `FORM_NOT_READ`, `FORM_MISMATCH`, `MANUFACTURER_MISMATCH`, `NO_CANDIDATES`).

### Try it end to end without the app
```bash
curl localhost:8080/api/health
curl -X POST localhost:8080/api/identify -F image=@photo.jpg
curl -X POST localhost:8080/api/identify/fields -H "Content-Type: application/json" \
  -d '{"name":"Парацетамол-Образец","strength":"500 мг","form":"таблетки","manufacturer":"Образец Фарм"}'
curl -X POST localhost:8080/api/products/sample-paracetamol-500-tab/retrieve -H "Content-Type: application/json" \
  -d '{"question":"Можно ли давать детям?","lang":"ru","k":3}'
```

### Add a real product
1. Add an entry to `data/catalogue.json` (`"sample": false`).
2. Copy the leaflet text from register.ndda.kz into a `.txt` file and run
   `python tools/ingest_leaflet.py --variant <id> --lang ru --source-url <url> --input leaflet.txt`
3. Check the printed section list, restart the backend.

### Backend evaluation
With the backend running, **from the repository root**: `python eval/run_backend_eval.py` (use `--split heldout` for held-out cases only).
Reports identification accuracy, confident wrong matches (main safety metric), top-1, field-level exact match for photo cases, and retrieval hit@1 / hit@3 next to the exact chance level — all with 95% Wilson intervals, per language; per-case CSV in `eval/results_*.csv` (git-ignored).
Useful flags: `--skip-identify` (retrieval only), `--retrieval a.json,b.json`, `--expect-method hybrid|bm25` (exit code 2 if any response came from another method, i.e. a silent fallback).
Photo cases: put photos in `eval/photos/` and add cases with `"image"` and `"expectedFields"` (see `eval/cases_identify.json`).

**Which case files mean something.** `eval/cases_retrieval_real.json` (28 cases, one real leaflet) is the meaningful retrieval set; its ground truth was drafted by the coding agent and is marked `"reviewed": false`. `cases_identify.json` and `cases_retrieval.json` use SAMPLE products with placeholder text and only prove that the pipeline runs. Measured numbers and what was *not* measured: [`eval/RESULTS.md`](eval/RESULTS.md).

## Android app

1. In Android Studio choose **Open** (or **File → Open**) and select the repository's
   `android/` directory, which contains `settings.gradle.kts`.
2. Wait for Gradle sync. In the toolbar choose the `app` configuration and an Android emulator.
3. Click **Run ▶**. The phone screen appears under **View → Tool Windows → Running Devices**.
4. To inspect the Russian interface without a server, enable **Учебный деморежим** in the
   settings gear inside the app. Demo answers are labelled and do not call the model.

For real answers start the backend separately, disable demo in the app, set the emulator server
address (normally `http://10.0.2.2:8080`) and allow local-network access when prompted.
See [Android setup and current integration](docs/android-setup.md) for details.

## Third-party components
Spring Boot (Apache 2.0), Jackson (Apache 2.0), Google Gemini API (vision, answers, embeddings), CameraX and Jetpack Compose (Android).
Test photos in `eval/photos_web/`: Wikimedia Commons, CC BY / CC BY-SA 4.0 / CC0, authors and links in `eval/photos_web/ATTRIBUTION.md`.
Leaflet text: the one real leaflet (Анальгин 500 мг) was taken from MedElement (https://medelement.com/); its source URL and retrieval date are stored with the leaflet. MedElement's terms allow citing parts of the text with a link to the source for personal, non-commercial use and forbid other copying or distribution without the rights holders' consent. **Whether storing the full text in this repository is permitted is unresolved**; see DECISIONS.md before making the repository public. Intended primary source for further leaflets: the State register of medicines of Kazakhstan, https://register.ndda.kz/.


## Android client

See [Android setup and current integration](docs/android-setup.md).
