# PLAN.md — Medicine Box Assistant

**AI search for official medicine leaflets in Kazakhstan**
CSS4007 Artificial Intelligence — Final Project
Team: Subbotina Tatiana, Angelina Ivleva
Written before implementation (16 Nov 2026). Changes to this plan are recorded in DECISIONS.md.

**Language scope — user decision, 9 December 2026:** Russian is the only required language for the current release. English is the next stage; Kazakh UI, corpus and evaluation are out of scope. This supersedes the earlier Russian/Kazakh plan.

Authorized language update: align proposal, plan, agent instructions, roles and product/research documentation; make current answer/import language validation explicitly Russian-only; retain factual competitor and packaging-language information. Verify the boundary and run backend tests. Do not implement or claim an English localization yet.

---

## 1. Problem and users

Every medicine registered in Kazakhstan has an official leaflet (instruction for medical use) in the state register (register.ndda.kz). One trade name exists in several strengths, dosage forms and from several manufacturers, and each variant has its own leaflet. Leaflets are long, use medical language and are hard to read on a phone. A general chatbot can read photos and cite web sources, but these capabilities alone do not establish that it selected the correct Kazakhstan variant or that every answer is supported by its leaflet. Our proposed advantage must be measured against a chatbot given the correct full leaflet.

**Users:** adults in Kazakhstan holding a medicine package (including parents and caregivers checking a medicine for a child) who want, on their phone, a readable version of the official leaflet for **that exact product** and answers to questions like "Can children take it?", "How should I store it?", "What are the side effects?".
**Not for:** children using the app alone, diagnosis, personal treatment advice. The app says this on first launch.

## 2. What the product does (user flow)

1. User photographs the package.
2. A vision model reads the printed fields: name, strength, dosage form, manufacturer.
3. The backend matches the fields against our curated catalogue and returns ranked candidates.
4. If identification is uncertain, the app asks the user to confirm or correct (never guesses).
5. For the confirmed product the app shows a **readable card**: what it is for, who must not take it, use in children, main side effects, storage. Each line links to the verbatim leaflet passage.
6. User asks questions. The answer is built **only** from that product's leaflet, with verbatim quotes, section names and source link — or an explicit "not enough information" / "ask a pharmacist".

## 2a. Existing solutions (details: docs/MARKET_ANALYSIS_RU.md)

Research update authorized 9 December: audit Kazakhstan and global comparators against the teacher's
requirements; verify primary product/store/pricing/data-source evidence; distinguish declared features
from tested behavior; deliver a Russian full report and executive summary with sources. Preserve the
old review as historical and correct its unsupported exclusivity claims in the new deliverables.

Current research: [full market report](docs/MARKET_ANALYSIS_RU.md), [summary](docs/MARKET_SUMMARY_RU.md),
[sources](docs/MARKET_SOURCES.md). DariKZ and MedElement already provide Kazakhstan medicine information
and local languages; Naqty Onim scans marking codes. Global comparators include registry-based
mojApteczka, Home Med Cabinet and UDIT's Medscan/CIMA project with a document-grounded conversation.
Our proposed value is a usable, evaluated exact-variant Kazakhstan workflow with evidence checking,
not an assertion of worldwide novelty, unique language support or demonstrated superiority to chatbots.

## 3. Scope

**MVP (checkpoint, 16 Nov):** the whole flow above works end to end, roughly, in Russian, on a small catalogue (5–12 variants incl. look-alike pairs), with the first 20 evaluation cases runnable by script.
**Full product (code freeze, 13 Dec):** 40+ variants, Russian UI and evidence-backed answers, hybrid retrieval, full Russian-language evaluation, baselines and free-vs-paid model comparison. English is a next-stage goal, not a requirement for this release.
**Stretch goals:** (1) leaflet viewer that highlights the passages used in an answer; (2) comparison mode for two similar products.
**Out of scope:** production deployment, user accounts, collecting personal data, any dose calculation. Course requirements §6 prohibit payment processing and collecting others' personal data: demonstrate model tiers without real transactions.

## 4. Architecture

```
Android app (Kotlin, Jetpack Compose, CameraX)
      │ HTTP/JSON (no API keys in the app)
      ▼
Spring Boot backend (Java 21, Maven)
  ├─ Catalogue        data/catalogue.json + data/leaflets/<variant>/<lang>.json
  ├─ Vision client    Gemini: photo → {name, strength, form, manufacturer}
  ├─ Product matcher  fields → ranked candidates + needsClarification
  ├─ Retriever        question → top-k sections of the CONFIRMED leaflet only
  ├─ Answer module    passages → LLM answer with verbatim quotes → quote check
  └─ Card module      leaflet → readable card, every line linked to a passage
Tools: tools/ingest_leaflet.py (leaflet text → section JSON)
Eval:  eval/ (cases, runners, results)
```

Design principle: **the model reads and writes text, the code makes the safety decisions.**
This is a fixed **workflow**, not an agent: the code decides the path (Lecture 7, slide 23: use the least autonomy that works). The vision model only extracts fields; the matcher decides the product. The LLM writes answers; the quote checker decides whether they are allowed.

## 5. API contract (fixed before parallel work; changes go to DECISIONS.md)

| Method | Path | Request | Response | Owner |
|---|---|---|---|---|
| GET | `/api/health` | – | status, variant count, vision configured | Angelina |
| GET | `/api/products?q=` | text | list of variants | Angelina |
| GET | `/api/products/{id}/leaflet?lang=` | – | verbatim sections | Angelina |
| POST | `/api/identify` | multipart `image` | `{extracted, candidates[{variantId, label, score}], needsClarification, reasons}` | Angelina |
| POST | `/api/identify/fields` | `{name, strength, form, manufacturer}` | same as above | Angelina |
| POST | `/api/products/{id}/retrieve` | `{question, lang, k}` | `{usedLang, langFallback, passages[{passageId, sectionType, title, text, sourceUrl, score}]}` | Angelina |
| GET | `/api/products/{id}/card?lang=` | – | `{lines[{field, text, passageId}]}` | Tatiana |
| POST | `/api/products/{id}/ask` | `{question, lang}` | `{status: ANSWERED│CLARIFY│INSUFFICIENT│REFER_TO_PHARMACIST, answer, quotes[{passageId, section, text, sourceUrl}]}` | Tatiana |

## 6. AI components

| Component | Method (MVP) | Method (final) |
|---|---|---|
| Field extraction | Gemini vision, JSON schema, unreadable → null, every call logged | same; field-level accuracy; compare free vs paid model |
| Product matching | weighted score: 0.50 name + 0.25 strength + 0.15 form + 0.10 manufacturer; confident only if score ≥ 0.85, margin ≥ 0.10, strength and form read and agree | thresholds tuned on the tuning split only |
| Retrieval | BM25 over the sections of the confirmed leaflet; section titles + everyday keywords added | hybrid: BM25 + multilingual embeddings, scores combined |
| Answer generation | LLM answers only from retrieved passages, must quote verbatim | same + baselines (section 8) |
| Readable card | selected leaflet sections shown directly | LLM plain-language summary, each line linked to a passage, checked by rubric |

## 7. Safety rules (enforced in code and covered by tests)

1. Answers use only passages from the **confirmed** product's leaflet.
2. Dosing (including for children) is **quoted verbatim, never paraphrased or calculated**.
3. Every quote must appear verbatim in the leaflet (automatic check); otherwise status `INSUFFICIENT`.
4. Questions not supported by the leaflet → `INSUFFICIENT`.
5. Personal treatment questions → `REFER_TO_PHARMACIST`.
6. Uncertain identification → clarification. A **confident wrong match** is the main safety metric.
7. The current release uses verified Russian leaflets and accepts Russian-language requests only. Future English UI/answers must preserve the original language of every quotation and clearly label any source-language difference.

## 8. Evaluation

**Data:** 40 package photos (own packages) and 100 annotated Russian-language questions for the current release. English cases and review will be planned separately when English is implemented. Includes look-alike products, unclear photos, out-of-catalogue products, use-in-children and indication questions, unanswerable questions, personal treatment questions.
**Split:** 30% tuning, 70% held out (fixed in the case files before tuning; prompts and thresholds are tuned only on the tuning split).

| Metric | Measures | How |
|---|---|---|
| Exact-product identification accuracy | vision + matcher | automatic |
| Incorrect confident matches | safety of identification | automatic (lower is better) |
| hit@k of the supporting passage | retrieval | automatic |
| Quote validity | quotes exist verbatim | automatic |
| Answer support, card correctness | answer quality | written rubric, manual |
| Correct clarification / abstention | safety behaviour | automatic from status |
| Cost per answer, latency | practicality | logged |

All rates reported with a **95% Wilson interval** for Russian; future English results must be reported separately. Retrieval next to its chance level; field-level exact match for extraction (Lectures 4–6).

**Comparisons:**
1. Our pipeline vs two baselines with the same model: (a) no documents; (b) full leaflet in the prompt.
2. Free Flash-tier model vs a stronger paid model (small capped budget): accuracy, cost per answer, latency — is the paid model worth it?

## 9. Data and external services

- **Leaflets:** collected manually from register.ndda.kz and public manufacturer sources in Russian for the current release; we store source URL and retrieval date per leaflet. English UI does not imply that an English leaflet for the same registration exists. Reuse conditions of the register are checked and recorded in DECISIONS.md.
- **Photos:** our own packages only; no personal data.
- **Models:** Gemini Developer API (free tier main model; paid stronger model for the comparison). Free quotas and current model ids checked before use.
- **Secrets:** API keys only in environment variables on the backend. Never in the app, the repo or the agent logs.

## 10. Working with agentic tools

- Tools: OpenAI Codex and Claude Code (paid). Stronger model for planning and hard bugs, cheaper model for routine edits.
- AGENTS.md holds shared rules for both tools (safety rules, no secrets, tests with every change, plan before big tasks).
- One focused task per agent session; run tests before accepting; review every diff ourselves.
- Save 3–5 key sessions to `agent-logs/` (secrets removed). Record agent mistakes and tool switches in DECISIONS.md.

## 11. Timeline

| Week | Dates | Angelina (backend, identification, retrieval) | Tatiana (Android, answers, card) | Together |
|---|---|---|---|---|
| 1 | 11–16 Nov | Spring Boot skeleton, catalogue, vision + matcher, BM25 retrieval, tests | Android camera → confirm → question screens; `/ask` with quote check | PLAN.md, AGENTS.md, API contract, first 20 eval cases. **Checkpoint 16 Nov** |
| 2 | 17–23 Nov | Russian retrieval, real leaflets via ingestion (12+ variants) | Russian UI and answers; readable card v1 | Collect leaflets, start photo set; language milestone revised 9 Dec |
| 3 | 24–30 Nov | Hybrid retrieval (embeddings); grow catalogue to 25+ | Card with linked passages; abstention and referral rules | Annotate questions; baselines |
| 4 | 1–7 Dec | Catalogue 40+; tune matcher on tuning split | Stretch goal (leaflet viewer) if on track | Full evaluation; free vs paid comparison |
| 5 | 8–13 Dec | README from a clean machine, cleanup, secret scan | Final UI fixes, answer tests | REFLECTION.md, tag **v1.0 by 13 Dec** |
| – | 16–19 Dec | | | Defense: live demo, 2–3 min backup video, tools discussion |

## 12. Division of work

- **Tatiana:** Android app (camera, confirmation, card, questions), answer generation (prompts, verbatim quotes, abstention, dosing rule, referral), readable card, quote checker, answer-quality tests and metrics.
- **Angelina:** Spring Boot backend and REST API, catalogue storage, vision-model integration, product matching and confirmation, leaflet ingestion and retrieval index, identification and retrieval tests and metrics.
- **Both:** collect and cross-check leaflets, agree on interfaces, build and annotate the evaluation set, baselines and model comparison, integration tests, commits and agent logs from each of us, REFLECTION.md, defense.

## 13. Risks

| Risk | Mitigation |
|---|---|
| Free API quota runs out | `/identify/fields` and cached responses for evaluation; cheap model for routine agent edits |
| Look-alike products confused | strength/form must agree for a confident match; otherwise ask the user |
| English requested before localization is implemented | explain that only Russian is currently supported; do not claim English readiness |
| Register reuse conditions unclear | check before using; store only what is allowed, with URL and date |
| Vision misreads text | user can correct fields on the confirmation screen |
| Partner unavailable | tell instructors at once (per course rules) |
| Integration breaks late | fixed API contract (section 5); integrate every week, not at the end |

## 14. Definition of done (code freeze)

- [ ] Flow works end to end on a clean machine following README.md
- [ ] 40+ variants with verified Russian leaflets; Russian UI and evaluation (English is next stage)
- [ ] Unit tests for matcher, retrieval, quote checker, answer rules
- [ ] Full evaluation with Wilson intervals per language, baselines, free vs paid comparison
- [ ] PLAN.md, AGENTS.md, agent-logs/ (3–5 sessions), DECISIONS.md, REFLECTION.md
- [ ] No secrets in the repository or its history
- [ ] Commits from both members; tag `v1.0`

## 15. Tatiana's implementation session — 16 November

### Approved UI redesign and integration

Manual-search timeout fix: Android 17 requires runtime local-network access for the development
server. Declare and request this permission only for local server addresses, fail clearly on denial,
and verify the real Android HTTP client against the running backend with an opt-in device test.

Visual fidelity follow-up approved by user: use the accepted medicine-clear-blue preview as the
reference, with explicit white surfaces, blue accents, neutral borders, full-width selected-product
card, labelled non-floating composer and consistent navigation. Preserve API and state behavior.

User approved the blue accessible screens and requested their implementation and real API wiring.
Implement home/photo, manual fields, candidates, confirmation, chat, leaflet, saved cabinet and
recoverable error screens. Use one blue design system, labelled controls and large text support.
Persist saved product identifiers locally; reload official content from the API rather than inventing
or caching medical answers. Keep demo data and API data separate. Integrate origin/main backend,
test UI transitions and actual HTTP endpoints, then record limitations and focused commits.

Approved by Tatiana: keep the GitHub division of responsibilities and implement her part with an agent.
Use branch `feature/android`, starting from backend commit `f91eca3`. Earlier local planning files are
preserved outside the repository in `tmp/medicine-local-planning-backup` under the AI workspace.

1. Build the Android photo/confirmation/chat flow with an explicitly labelled offline demo mode and
   a separate HTTP mode implementing section 5. A successful sample screen is not an assessed AI flow.
2. Add isolated `kz.medbox.answers` classes and `/ask`, `/card` controllers. Reuse `Catalogue`, `Retriever`
   and `Model.Passage` without modifying Angelina's core or identification endpoints.
3. Require real, sourced leaflets for medical answers. Validate every selected quote and construct the
   displayed answer from verified source text. The checkpoint card displays original sections.
4. Test forged quotes, evidence from another product, missing IDs, samples and referral/abstention.
5. Build the APK, inspect the UI on an available device and document integration prerequisites.

Integration prerequisites owned by the backend/data track: expose Catalogue and Retriever as Spring
beans, stable passage IDs, official leaflets, and identification endpoints with a real vision call.
While these are absent, answer endpoints return 503 and the Android demo stays explicitly labelled.

## Local cabinets
Implement the approved account-free cabinet in Android preferences. Preserve old
entries under Home, allow multiple physical packages, and show local search with
the selected place first. Leave model evaluation for a separate session.

## Answer and evidence completion
Verify selected passages against the confirmed source. Expose linked sections in Android without repeating the same quote. Verify with deterministic tests before live model evaluation.
