# REFLECTION

> **DRAFT, not final.** Parts marked **[ANGELINA WRITES]** and **[TATIANA WRITES]** must be written by the person
> in their own words. They are examined personally at the defense, and the course says "the agent wrote it" is not an
> answer. The factual parts below were written from the repository and the session logs; check each one.

## 1. What the product is and what state it is in (facts)

Medicine Box Assistant: photo → exact product → official leaflet → answers with verbatim quotes.
Backend: Angelina. Android app and the answer module (`/ask`, `/card`): Tatiana.

What works: the backend runs, matching, retrieval and quote rules are covered by unit tests (all pass with fakes,
no network). Retrieval on one real leaflet was measured with BM25 only (`eval/RESULTS.md`).

What the proposal promised and we did **not** deliver:
- 40+ products and 40 photos. The catalogue has 1 real product and 5 fictional ones. There is 1 real photo.
- Kazakh. The release was narrowed to Russian on 9 Dec. We do not have a recorded instructor approval.
- A measured baseline comparison (no documents / full leaflet in the prompt), a measured free-vs-paid comparison,
  measured vision identification and measured answer quality. The code for the model switch exists; the runs do not.
- Hybrid retrieval is implemented and unit-tested but was not measured against the live API.

## 2. What we delegated to the agents (facts from the logs)

- Claude Code (from the 16 Nov checkpoint): backend skeleton, matcher, BM25 retriever, Gemini vision client and its
  retry logic (`agent-logs/01-gemini-reliability.txt`). Earlier work used claude.ai with an agentic workspace; a web
  chat is not an accepted main tool, so that part should not be counted as agentic work.
- Antigravity (13 Dec): merging the two branches, the manufacturer rule, hybrid retrieval, the free/paid switch,
  the real-leaflet eval cases, eval-runner changes, documentation (`agent-logs/05-antigravity-backend-freeze.txt`).

## 3. Where the agents were wrong, and how it was noticed (facts)

- **Documentation claimed a fix that did not exist.** DECISIONS.md (16 Nov) said `MANUFACTURER_MISMATCH` and its
  tests were added. The code had neither. It surfaced only when the code was read against the document two days before
  the freeze. A passing test suite did not catch it, because no test existed to fail. Lesson: a claim in a document
  is not evidence; a test that fails without the fix is.
- **The agent first assumed a JRE could compile** ("No compiler is provided"), declared a test double `final` and then
  subclassed it, and used a method from another package that was package-private. The compiler caught all three.
- **Ground truth written by the agent.** The 28 real retrieval cases were annotated by the agent from the leaflet it
  was testing. That is circular unless a human reviews them; they are marked `"reviewed": false`.
- **Pre-existing data problem.** The old 20 eval cases run on placeholder text. They look like results and are not.

## 4. Tools: free vs paid, and why **[ANGELINA WRITES]**

Which tools did you use for the backend, were they paid or free, and why? (You are asked about this at the defense.)

## 5. My own experience with the agent **[ANGELINA WRITES]**

What did you ask it to do, what did you check yourself, what did you reject or correct, and what did you learn?
Be specific: name a file and a decision from `ProductMatcher`, `Retriever`, `GeminiEmbedder` or `ModelProfile`.

## 6. What I would do differently **[ANGELINA WRITES]** / **[TATIANA WRITES]**

(Suggestions from the facts above, to be accepted or dropped by you: collect real leaflets and photos in week 1
instead of building on placeholders; write the evaluation cases and have a human review them before building the
retriever; never record a fix in DECISIONS.md before its test exists; ask the instructor in writing before dropping a
language that the proposal promised.)

## 7. What I think of the tools **[ANGELINA WRITES]** / **[TATIANA WRITES]**

Your opinion, honestly: where they saved time, where they cost time, what you would trust them with and what not.
