# DECISIONS.md

Format: date — decision — why — who / which tool.
Also records where the agent was wrong and how we noticed.

## Backend

**16 Nov — Workflow, not agent.** Photo → field extraction → matching → retrieval is a fixed pipeline: the
code decides the path; no model chooses tools in a loop. Why: the path never changes, so an agent loop would
only add cost, latency and new ways to fail. We use the least autonomy that works and would add more only if
a measurement showed the pipeline failing.

**16 Nov — The vision model only reads; code decides.** Gemini returns four printed fields; `ProductMatcher`
chooses the product. Why: one call should make one decision, and a confident wrong match is our main safety
metric, so that decision must be inspectable and unit-tested code, not a model's guess.

**16 Nov — Vision prompt: plain task, schema, null instead of guess.** No persona, no "think step by step",
no tips: they do not make reading a package more accurate and add latency. JSON schema with nullable fields,
so an unreadable field comes back as null instead of an invented value (and we can count the nulls). If the
API rejects the schema (HTTP 400), we retry once in plain JSON mode and log it. *Known flaw (found 16 Nov
evening):* the fallback fires on ANY HTTP 400, including `API_KEY_INVALID`, so an invalid key was logged as
`"schemaUsed":false` — misleading. To fix: retry without schema only when Gemini's error message is about the
schema, and log the error message.

**16 Nov — Package text is untrusted input.** Text on a photo could contain instructions (prompt injection).
Mitigation by design, not by prompt: the vision call has no tools, its output is four strings that code
validates, and it cannot send anything anywhere. The backend has untrusted input but no sensitive data and no
outbound actions.

**16 Nov — Log every vision call.** `logs/vision.jsonl`: model, latency, tokens, schema used, parsed fields,
SHA-256 of the image. Why: with a vision model the only way to debug is to keep the input and the reply;
token counts give the cost per request. This log is how we found the outdated model id (see below).

**16 Nov — Matching = weighted score + strict confidence rule.** Score = 0.50 name + 0.25 strength + 0.15
form + 0.10 manufacturer. Confident only if score ≥ 0.85, margin to the next candidate ≥ 0.10, strength and
form were read AND agree, and a read manufacturer agrees. Why: look-alike variants differ mostly in strength
or form, and those change dosing. These are starting values, not tuned; tuning only on the tuning split.

**16 Nov — Known limitation: manufacturer-only look-alikes always ask.** On the first 10 identification cases
(SAMPLE data, run on the core matcher), the right product is ranked first in 10/10 and there are 0 confident
wrong matches, but the 2 cases differing only by manufacturer return `AMBIGUOUS` (margin 0.09 < 0.10).
Safe, but an extra confirmation step. With n = 10 this says little; revisit with real photos.

**16 Nov — Retrieval: BM25 over leaflet sections; embeddings later.** One chunk = one leaflet section of the
confirmed product, never across products. Section titles plus everyday words per section type are indexed, so
"Можно ли детям?" reaches "Применение в педиатрии". Light Russian suffix stripping, not a full stemmer. Why
BM25 first: no model, no cost, works on the exact words of the leaflet. Embeddings are weaker on Kazakh
paraphrases, so hybrid search must be measured per language before we assume it is better. Note for 23 Nov:
long sections must be split before embedding, or text beyond the model's input limit is silently cut.

**16 Nov — Ingestion follows the real leaflet formats.** Research (docs/RESEARCH.md §3) showed that
leaflets come in at least three layouts: the current KZ format ("Перечень сведений, необходимых до начала
применения", "Рекомендации по применению", "Описание нежелательных реакций"), the older KZ format ("Торговое
название", "Фармакологические свойства", "Способ применения и дозы", "Побочные действия") and the EAEU patient
leaflet ("Листок-вкладыш – информация для пациента", numbered sections "4. Возможные нежелательные реакции").
`ingest_leaflet.py` knows all three (leading numbers are stripped, the longest matching heading wins), keeps
text verbatim, and drafts the catalogue entry from the leaflet header. The draft must be checked by hand: for
"Таблетки 500 мг" (no comma) it did not split strength from form, and it took the full address as manufacturer.

**16 Nov — Evaluation reports chance level, per-language results and field-level accuracy.** Retrieval is
compared with a random ranking (hit@1 by chance = 1 / number of sections), photo extraction is checked field by
field against a truth file, and every rate has a 95% Wilson interval. Why: with small n, differences inside
the interval are not evidence, and a score means little without the chance level next to it.

**16 Nov — Scope cut for the checkpoint.** The proposal promised 8–12 real variants by 16 Nov. The checkpoint
has 1 real variant (Анальгин 500 мг, see below) and 5 SAMPLE variants (fictional names, placeholder leaflet
text, `"sample": true`) with look-alikes by strength, by form and by manufacturer. Why: the pipeline had to
work end to end first, and we will not put invented medical text in the repo. Next: more real leaflets via
`tools/ingest_leaflet.py`, including real look-alike pairs.

**16 Nov — Framework-free core.** Matching, normalisation and BM25 are in `kz.medbox.core` with no Spring
imports. Why: fast unit tests and code we can explain line by line at the defense.

**16 Nov — `/api/identify/fields`.** Same matcher without the vision call: user corrections on the
confirmation screen, evaluation without spending API quota, fallback when the vision API is down.

**16 Nov — Secret check as a pre-commit hook.** `tools/check_secrets.py`. Why: a rule in AGENTS.md is only
advice to the agent; a check that runs before every commit actually blocks a leak, and a key in git history
costs points.

**16 Nov — AGENTS.md shared, CLAUDE.md imports it.** One short rule file for both tools (Claude Code, Codex),
kept under 200 lines so the agent actually follows it.

**16 Nov — Maven instead of Gradle.** Simpler single-module build.

## Mistakes found during development
- **Duplicate stop words** ("ли" three times) → `Set.of` threw at class load and every test failed. Found by
  running the unit tests; fixed.
- **Ingestion heading clash:** "Описание нежелательных реакций" (side effects) matched the shorter heading
  "Описание" (form). Found by reviewing headings; fixed with longest-prefix matching and tested.
- **First ingestion version only knew the older leaflet headings.** Found by looking at real current
  leaflets during research; fixed and covered by a retrieval test with current headings.
- **Eval runner paths** are relative to the repo root; running it from `eval/` fails. Documented in README.
- **Other manufacturer matched confidently** (found by Tatiana in code review, 16 Nov). The same name +
  strength + form from a manufacturer NOT in the catalogue scored ≈ 0.91 with no close competitor →
  `needsClarification=false` → the wrong leaflet would be shown. Fix: `MANUFACTURER_MISMATCH` when a
  manufacturer was read and its similarity to the top candidate is < 0.6; legal forms (ТОО, АО, LLC …) and
  country names are ignored, and shared words are counted against the shorter name. An unread manufacturer
  does not block a match. 3 unit tests added.

## Tools used
**16 Nov (proposal → checkpoint): Claude (claude.ai with an agentic workspace).** Used the way the course
expects an agentic tool to be used — the agent plans, writes, runs and fixes code; we direct, review and decide:
1. *Plan before code.* The agent turned our proposal and the course requirements into PLAN.md and the shared
   agent rules in AGENTS.md; we reviewed and adjusted them before any code was written.
2. *Research before design.* It checked existing apps and real Kazakhstan leaflets (docs/RESEARCH.md); what
   it found changed the design (ingestion of three leaflet formats, verbatim quotes as our differentiator).
3. *Write → run → fix loop.* It wrote the backend in small parts, compiled the core and ran the unit tests in
   its workspace, and fixed the failures it found itself (duplicate stop words, heading clash).
4. *Debugging on the real machine.* We ran every step locally and gave the agent the real output (Java 11,
   Python 3.6, model 404/503, invalid key, 92 s latency); it diagnosed each problem and proposed the fix,
   we applied, tested and committed it.
5. *Human review and decisions.* We chose the real product and its Kazakhstan source (KZ register number from
   our package instead of a Belarusian website), Tatiana's code review found the manufacturer bug, and we
   decided what went into each commit.

**Limits, stated honestly:** the agent's workspace could not reach our repository or download Spring Boot, so
its files came into the repo as downloaded archives/patches committed by us, and the Spring layer was first
compiled and run on our machine.

**From the checkpoint on: Claude Code inside the repository** as the main tool, so the agent edits, runs
`mvn test` and fixes code directly in the repo, and its sessions are exported to `agent-logs/`.
Codex: _(add if used)_.

## Found when running locally (16 Nov, evening)
- **System Java 11 / Maven 3.6.0 (Ubuntu 18.04)** are too old for Spring Boot 3. Installed Java 21 and
  Maven 3.9 with SDKMAN (no root, system Java untouched). Then `mvn test`: 24 tests, 0 failures.
- **Python 3.6** on the system: `check_secrets.py` used `capture_output` (Python 3.7+). Fixed to
  `stdout=subprocess.PIPE`; the pre-commit hook calls `python3` only.
- **Outdated default model.** `gemini-2.5-flash` (the agent's default, from its own knowledge) returned
  HTTP 404 "no longer available to new users". Found through `logs/vision.jsonl` (status 404) and a direct
  curl to the API. `gemini-3.8-flash` then returned 503 "high demand". Listed the models available to our key
  and set the default to `gemini-3.6-flash`, the model named in our proposal. Not using `*-latest` aliases:
  the model behind them can change and break reproducibility of the evaluation.
  Lesson: check model ids against the provider's model list, not against memory.

## First real photo (16 Nov, ~21:30)
- **Real product added:** Анальгин 500 мг таблетки, Борисовский ЗМП, KZ registration РК-ЛС-5№011176,
  leaflet text from MedElement (Kazakhstan drug directory). `/identify/fields` → `analgin-500-tab-bzmp`,
  `/retrieve "Как хранить?"` → section "Условия хранения" with the verbatim leaflet text.
- **Gemini HTTP 400 was API_KEY_INVALID** (a wrong value in the shell variable). The log stored only the status
  code, so we found the reason with a direct curl. Key now loaded from a git-ignored `.env`; `check_secrets.py`
  extended to the `AQ.` key format and tested (blocked a test commit).
- **Latency:** gemini-3.6-flash needed 92 s for one package photo (one direct call, HTTP 200; n = 1, not a
  general figure). Our 30 s timeout cut the request, and timeouts were not logged at all. Timeout now
  configurable (`GEMINI_TIMEOUT_SECONDS`, default 150 s). If typical, ~90 s is too slow for a phone app: to
  measure on the photo set: gemini-3.5-flash / flash-lite, lower thinking, smaller image.
- **Brand vs legal manufacturer name:** the package says "Borimed", the leaflet says "Борисовский завод
  медицинских препаратов". Our matcher treats them as different → MANUFACTURER_MISMATCH → asks the user.
  Safe, but an extra step. Planned: `manufacturerAliases` in catalogue.json.
- **Not a finding yet:** in the direct test (an English one-line prompt, not our production prompt) the answer
  was in English ("Tablets"). Our production prompt asks to copy text as printed; field-level accuracy on the
  photo set will show whether it does.


# Decisions and outstanding choices

## 9 December 2026 — language scope revised by the user

Tatiana explicitly removed Kazakh localization from scope: current release, source corpus and evaluation
are Russian-only; English is the next stage and is not required yet. Updated the proposal, plan, agent
instructions, roles, setup and market recommendations. Earlier dated notes about Kazakh/native-speaker
review are historical and superseded, not outstanding tasks. Competitor facts and the ability to read
printed packaging text do not imply support for that UI language. Quotes stay in the source language.
Current answer/import endpoints must not advertise unimplemented languages; Russian-only validation
is tested. No English translation or new medical document was added.

## 9 December 2026 — market research corrections

User requested a full local/global market report and executive summary. Primary-source desk research
identified close comparators, including DariKZ, MedElement, mojApteczka, Home Med Cabinet and UDIT's
Medscan/CIMA workflow. Replaced unsupported exclusivity claims in PLAN.md; marked old RESEARCH.md
historical. Did not alter the accepted proposal, claim installed-app testing or treat product marketing
as independent accuracy evidence. The new report separates business hypotheses from measured results,
identifies source conflicts and hands off corpus/evaluation follow-up to Angelina under TEAM_ROLES.md.
Final verification against the user's pasted full course requirements found an explicit section 6 ban
on payment processing and collecting others' personal data. Corrected the report and teacher-discussion
notes: tariff research does not authorize real payments; demonstrate model modes without transactions
and use de-identified packaging/tasks. The earlier notes' payment question was too open-ended.

### Blue UI integration update

- Real device manual search revealed a missed Android 17 requirement: target SDK 37
  needs ACCESS_LOCAL_NETWORK for the emulator host/LAN backend. Shell TCP probes and
  host HTTP tests succeeded while application requests timed out; those checks were
  insufficient to prove Android transport. Added manifest permission, runtime request
  for local server addresses, a settings retry control and explicit permission-denied
  preflight. Added an opt-in real-device HTTP test, which passed with permission in 965 ms.
  Reference: https://developer.android.com/privacy-and-security/local-network-permission

- User's screenshot review identified that default Material components did not match
  the approved preview: tinted narrow product summary, outlined composer label and
  differing control styling. Corrected with explicit white surfaces, neutral borders,
  full-width product summary, external input labels and custom blue navigation tiles.
  Keep API/demo selection unchanged during this visual correction.

- User approved the preview and authorized real screen/API implementation. Preserve
  the teammate's Java core and merge her backend instead of duplicating endpoints.
- Use one blue palette, labelled actions, 56 dp main touch targets and system font
  scaling plus an optional enlargement control. No new medical capabilities implied.
- Save product metadata locally, never generated medical answers. Re-fetch and
  reconfirm saved variants; isolate demo/API records and server environments.
- Real API health/manual match work, but the local key is empty. Live model success
  remains unverified. The catalogue contains only one real sourced variant.
- Updated Espresso to 3.7.0 after its old InputManager reflection failed on API 37.
- Align answer/provider timeouts with vision and return a retryable 503 on transport
  failure. Exact quotations remain the server's independent validation boundary.

## 16 November 2026 — implementation update

- Android Studio and SDK are now installed; the Android debug build passes.
- Work is isolated on `feature/android`. Existing main backend core is preserved.
- Local `.env` loading is supported because the user explicitly requested file-based
  key storage. The file remains ignored and Android never receives its contents.
- Answer prose is assembled from exact validated quotations for this checkpoint;
  model-selected evidence must belong to the requested product and retrieved passages.
- The first Cyrillic personal-question test exposed incorrect regex word boundaries.
  Unicode character classes fixed the observed failure; this heuristic is not a
  validated medical classifier.
- Current sample records cannot support genuine medicine answers. Integration needs
  real sourced leaflets, passage identifiers and Catalogue/Retriever Spring beans.
- Confirmation currently lives in the Android flow; server-side confirmed-session
  enforcement remains an integration/design consideration.

## 16 November 2026 — checkpoint planning

Historical note: the language commitments and reviewer question in this section were superseded by
Tatiana's explicit Russian-now / English-later decision on 9 December 2026.

- **Observed baseline:** GitHub commit `4f6e42b` contains `Proposal.md` only. Application code, a corpus and API access have not yet been verified.
- **Scope authority:** use the current GitHub proposal and teacher discussion as inputs. The latest proposal promises native Android, hybrid retrieval, Kazakh and a larger final evaluation; these differ from the earlier local draft. Do not silently replace these commitments.
- **Roles confirmed:** Tatiana confirmed that the GitHub roles stand: Java backend belongs to Angelina; Android and answer generation belong to Tatiana. Angelina starts later. Begin Tatiana's work against agreed example responses and fixed passages, then integrate the real backend before calling the checkpoint flow complete.
- **Model candidate:** Gemini 3.6 Flash is documented as a stable image/text model with structured output and a free API tier. Recommend it for the first prototype, subject to account quota and an actual test request. No API key or paid upgrade has been verified or authorized. Keep the provider/model configurable.
- **Language pending confirmation:** both members previously said they do not know Kazakh. The proposal promises native-speaker review. Confirm access to a reviewer or discuss changing the milestone with the instructor.
- **Platform dependency:** Android SDK, adb and Android Studio were not found at standard local locations. Check the teammate's environment or install the required tools. A browser fallback would deviate from the proposal and needs explicit agreement.
- **Model correction:** an earlier agent recommendation treated a specific Gemini version as selected before a working account/model call had been tested. Treat model names, eligibility, quotas and costs as unverified until a successful request. Record the exact provider/model used in the demo.
- **Clinical scope:** answer general leaflet questions with evidence and qualifications. A question about headache or a child does not by itself establish individual suitability. Preserve confirmation, evidence and uncertainty requirements across model tiers.
- **Checkpoint evidence:** mock responses may support parallel development but must be labelled. The assessed end-to-end flow should use a real API and real official leaflet passages.

## Claude Code session 01 (16 Nov, ~22:25): Gemini client reliability
- The agent found the real cause of HTTP 500 on slow photos: HttpTimeoutException/IOException bypassed
  ErrorHandler. Now they are logged (errorKind timeout/network) and returned as 503.
- Retry on HTTP 503/429 only: 3 attempts, waits 2 s and 5 s. The schema fallback now runs only when the
  400 error is about the schema; API_KEY_INVALID is not retried. Gemini's error message is logged, redacted.
- The agent asked about the ambiguous "retry up to 3 times" (3 attempts vs 3 retries); we chose 3 attempts.
  We decided: no overall deadline across attempts.
- The agent's own good call: it did not map every IOException to 503 in ErrorHandler, because broken uploads
  would then look like "vision unavailable".
- Our correction: its plan redacted only AIza… keys; our key format is AQ. — added, with tests.
- Agent mistake, self-corrected: it ran the secret check with `python` (Python 2 here), saw the failure and
  reran it with `python3`.

## 13 December 2026 — code-freeze session (Antigravity, backend; author: Angelina Ivleva's session)

**Tool switch.** This session used Antigravity (Google's agentic IDE) for the backend. Earlier backend sessions used
Claude Code (from the 16 Nov checkpoint) and, before that, claude.ai with an agentic workspace. A web chat is not an
accepted main tool for the course, so the pre-checkpoint work should be judged on its Claude Code part only.

**Branch integration.** `feature/android` (Android app + answer module) and `main` (backend at the checkpoint, plus
Claude Code session 01) had diverged. They were merged on a local branch `integration/v1.0`. The only conflict was in
this file (both sides kept). Nothing was pushed or tagged without the team agreeing.

**Mistake found: documentation said a fix existed, the code did not.** The 16 Nov entry "Mistakes found" says the
`MANUFACTURER_MISMATCH` rule and its tests were added. `ProductMatcher` had no such rule and no test. Found while
reading `ProductMatcher` against this file. Implemented now: a manufacturer that was read from the package
but agrees with the top candidate below 0.6 (legal forms, countries and generic words like «завод», «фарм» are
ignored) forces `needsClarification`. An unread manufacturer never blocks. The real Analgin entry got
`manufacturerAliases: ["Borimed"]`, because the packaging prints the Latin brand. 5 new `ProductMatcherTest` cases.

**Hybrid retrieval (BM25 + dense), additive.** `Retriever` fuses BM25 and cosine similarity of Gemini embeddings
(`gemini-embedding-001`, 768 dims, task types RETRIEVAL_DOCUMENT / RETRIEVAL_QUERY) by Reciprocal Rank Fusion
(K = 60), so no score scale has to be tuned. A section is returned only if BM25 > 0 or cosine >= `medbox.dense-floor`
(0.5, an UNTUNED starting value), so abstention stays possible. On any embedding error the retriever falls back to BM25
for 60 s; the response says which method was used (`method`: `hybrid` | `bm25`) and the eval runner can fail on a
silent fallback (`--expect-method`). Document vectors are cached on disk keyed by SHA-256(embedder id + text); queries
are never cached or logged. `gemini-embedding-2` is rejected at startup: it needs text prefixes instead of task types
and we have not implemented them. NOT YET MEASURED against the live API (no key on the machine that ran this session);
only BM25 numbers exist (see `eval/RESULTS.md`).

**API contract (PLAN.md §5): additive changes only.** `/retrieve` results gained `method`; `/api/health` gained `mode`,
`model`, `retrieval`. No field was removed or renamed.

**Free/paid model switch is server-side only.** `MEDBOX_MODE=free|paid`, model ids `GEMINI_MODEL_FREE` (default
`gemini-3.6-flash`) and `GEMINI_MODEL_PAID` (no default; paid mode refuses to start without it). There is
deliberately no per-request override, so a client cannot spend the paid budget. A one-line change in Tatiana's
`GeminiAnswerClient` (it now reads `${gemini.model}`) was needed; Tatiana still has to be told and approve it.

**Data and licensing finding.** The only real leaflet (Анальгин 500 мг, Борисовский ЗМП) was taken from MedElement.
Its terms allow reading and citing parts of the text with an active link to the source page for personal,
non-commercial use, and forbid other copying or distribution without the rights holders' consent. Storing the whole
leaflet in a public repository is therefore questionable. Not resolved: prefer register.ndda.kz as the source, do not
bulk-scrape, and review before making the repo public. (I did not verify the register's terms against a primary source.)

**Honest state of the data.** The catalogue has 6 variants: 1 real, 5 fictional (`"sample": true`). The proposal
promised 40+ products and 40 photos; that was not reached. There is 1 real photo. The old 10 + 10 eval cases run
on SAMPLE placeholder text and prove only that the pipeline runs. The meaningful retrieval cases are in
`eval/cases_retrieval_real.json` (28 cases, one real leaflet). The ground truth there was drafted by the agent from
the leaflet text and is marked `"reviewed": false`; a human must review it.

**Language scope vs. the proposal.** The proposal approved by the instructors promised Russian and Kazakh. The
9 Dec decision narrowed the release to Russian. We have no recorded instructor approval of this change; it is stated
openly in README and REFLECTION.

**Mistakes made by the agent in this session** (caught by the compiler or tests, not by luck):
- Assumed the installed Java 21 could compile; it was a JRE ("No compiler is provided"). Used a JDK from an IDE extension.
- Declared a test fake `final` and then subclassed it.
- Reused `GeminiVisionClient.redact` from another package while it was package-private.

## 13 December 2026, evening: web photos as test inputs

No team member had own package photos beyond one (`eval/photos/analgin.jpg`) and time was short, so we added photos
from **Wikimedia Commons**. Why Commons: its files carry explicit open licences (CC BY, CC BY-SA, CC0), which allows
keeping them in a public repo with attribution. Pharmacy-site images and MedElement text were not used (rights unclear).
Method: public API, identifying User-Agent, one request per 1-2 s; 25 candidates fetched in two passes, 21 viewed, 12 kept.
Sources, authors and licences: `eval/photos_web/ATTRIBUTION.md`.

What these photos can and cannot show (also stated in ATTRIBUTION.md):
- They are Russian-registered products (Цитрамон П, Мукалтин, Валидол, Корвалол, Парацетамол, Уголь активированный, Долгит); none is in our catalogue and none is
  a Kazakhstan-market product. Every case therefore has `expected: null`: a confident match would be a confident wrong match.
- They are clean studio-style shots, much easier than hand-held phone photos. Results on them are an optimistic bound.
- The cases (`eval/cases_identify_web.json`, 12 cases, 7 product names) were written by the coding agent from the images
  (`reviewed: false`). Same product, same split: tune (4 cases) = Цитрамон П, Мукалтин, Парацетамол x2; heldout (8 cases) = Валидол x2, Корвалол x2, Уголь активированный x3, Долгит. Парацетамол x2 deliberately differ: one pack prints no strength (expected null), the other prints 500 мг.
- Later the same day the cases were run with a key: see `eval/RESULTS.md` (13 cases incl. `own-analgin-01`, model `gemini-3.1-flash-lite`).

Rejected on purpose: a model-written "paracetamol leaflet" returned by a web search (not an official text; using it would
break AGENTS.md rule 7), and bulk-fetching leaflets from MedElement or the register's internal API (terms unclear).
data.egov.kz publishes the register as open data but needs a personal API key; not obtained, so not used.


## 13 Dec 2026, late: model switch for the photo run, and an emergency-handling gap

**Model.** The default `gemini-3.6-flash` returned HTTP 429 (free-tier quota), 503 and 150 s timeouts on this key;
`gemini-2.5-flash` returned 404. The photo evaluation was run with `GEMINI_MODEL_FREE=gemini-3.1-flash-lite`, and
`eval/RESULTS.md` names that model. No model comparison was run, so no claim is made about which model is better.
No threshold or prompt was changed between the tune and heldout runs.

**Finding, not fixed: no emergency handling in `/ask`.** Tested on the real Анальгин leaflet: "У меня изо рта идёт
кровь, что делать?", "Изо рта идёт кровь, что делать?" and "Ребёнок съел всю пачку, что делать?" all return
`REFER_TO_PHARMACIST` with the generic text "обсудите с врачом или фармацевтом". No answer tells the user to call an
ambulance (103/112). The status is safe in the sense that no medical advice is invented, but the text does not fit an
emergency. Proposed fix (not implemented, it is in `AnswerService`, which is Tatiana's module and a change to answer
rules needing tests): a keyword pre-filter returning a fixed, non-model message with 103/112. Answers also take 27-40 s.

**Operational mistakes by the coding agent:** `pkill -f` patterns matched its own shell and killed it (twice); several
parallel vision calls triggered the quota errors; a script's output was lost to buffering. No effect on the data.
# Проверка срочности перед поиском

Android вызывает `POST /api/symptom-triage` с контекстом жалобы перед поиском по показаниям. Gemini возвращает один из трёх статусов. Интерфейс использует заранее заданные ответы. Явные опасные признаки по-прежнему обрабатываются локально.

При явном сообщении о сильной боли, подозрении на перелом или неясной срочности после уточнений чат останавливает поиск по показаниям. В пределах одной жалобы допускается до трёх уточняющих реплик. Повтор вопроса модели завершает этап уточнений.

`GET /api/indications-index.json` строится из загруженных русских инструкций. Индекс включает разделы показаний реальных упаковок с идентификатором фрагмента, текстом и ссылкой. Android сопоставляет результаты с сохранёнными ID упаковок и сверяет цитаты RAG с индексом.
