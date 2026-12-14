# REFLECTION

> **DRAFT, not final.** Sections 4-7 for Angelina were drafted by the coding agent *from Angelina's answers to three
> questions and from the session facts*; she must read every sentence, change what is not true, and delete this note.
> Angelina's sections incorporate her answers. Tatiana's section is based on the project history. Both should review
> their sections before the individual defense.

## 1. What the product is and what state it is in (facts)

Medicine Box Assistant: photo → exact product → official leaflet → answers with verbatim quotes.
Backend: Angelina. Android app and the answer module (`/ask`, `/card`): Tatiana.

What works: the backend runs, matching, retrieval and quote rules are covered by unit tests (all pass with fakes,
no network). Retrieval on one real leaflet was measured with both BM25 and hybrid search (`eval/RESULTS.md`).

What the proposal promised and we did **not** deliver:
- 40+ products and 40 photos. The catalogue has 1 real product and 5 fictional ones. The photo evaluation used one team photo and 12 openly licensed out-of-catalogue images.
- Kazakh. The release was narrowed to Russian on 9 Dec. We do not have a recorded instructor approval.
- A measured baseline comparison (no documents / full leaflet in the prompt), a measured free-vs-paid comparison,
  measured answer quality. A limited vision run is documented in `eval/RESULTS.md`.
- Hybrid retrieval was measured through the live API on 28 cases from one real leaflet. The held-out answerable results matched BM25. The ground truth awaits human review.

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

## 4. Tools: free vs paid, and why (Angelina)

- This session (13 Dec) I used **Antigravity on a free tier**, with Claude Sonnet 5.5 as the model it selected.
- The product itself calls the **Gemini Developer API free tier** (no paid model id was configured; paid mode exists
  in code but was never used or tested against the live API).
- `agent-logs/01-gemini-reliability.txt` is listed under my name. I ran that Claude Code session myself, on a **paid
  plan** that I (or my family) paid for.
- Why I used a free tier this time: the course says a paid tool is not required, so I did not pay for the final session.

## 5. My own experience with the agent (Angelina)

What I did myself, and what I did not:
- I read and understood `ProductMatcher` (how the score is built and how `MANUFACTURER_MISMATCH` forces a
  clarification question), the hybrid `Retriever` (BM25 and embedding ranks combined by Reciprocal Rank Fusion, with a
  minimum cosine so that "nothing found" is still possible) and `ModelProfile` with the free/paid configuration.
- I did **not** run `mvn test` or the evaluation myself, and I have **not** reviewed the expected answers of the 28
  retrieval cases yet (the agent wrote them from the leaflet; they are marked `reviewed: false`).
- Decisions I made during the session: use the existing backend and Android work instead of starting again; use the
  Gemini free tier; keep the repo-local git identity and leave the global one alone; keep the MedElement leaflet for now
  and disclose the licence problem; push the new branch only and tag `v1.0` after Tatiana agrees; push myself instead of
  giving the agent a token that worked; use openly licensed web photos because I had no more photos of my own.
- One agent suggestion I accepted: hybrid retrieval. The agent proposed it in its plan and I approved it. I kept the
  BM25 fallback, so the app still works without an API key and the response says which method was used.

## 6. What I would do differently (Angelina; confirm or delete each line)

- Collect real leaflets and real photos in the first week instead of building on placeholders; the catalogue ended with
  1 real product, far from the 40 we promised.
- Write the evaluation cases first and have a person review them before building the retriever, so that the agent is
  not grading its own work.
- Never write a fix into DECISIONS.md before its test exists (the `MANUFACTURER_MISMATCH` note was there for weeks without code).
- Ask the instructors in writing before dropping a language the proposal promised (Kazakh).
- Never put an access token into the chat with the agent; I pasted one so the agent could push, which left it in the
  session transcript, and I had to revoke it afterwards. Push manually or log in with the tool's own login flow.

## 7. What I think of the tools (Angelina)

My honest view: the agent was **fast and useful, but I had to check its claims; it said things were done that weren't.**
The clearest case in this repo: DECISIONS.md said `MANUFACTURER_MISMATCH` and its tests existed, and they did not, until
the code was read against the document two days before the freeze. Tests and the compiler caught the smaller mistakes
(a JRE used instead of a JDK, a class declared `final` and then subclassed). So I trust the agent with boilerplate and
tests, and I do not trust a sentence of the form "done" without a test that fails when the thing is missing.
Where it saved me time: writing code and tests that I would have written slowly myself.

## 8. Android development and evaluation (Tatiana)

Tatiana used Codex to implement the Compose screens, connect the Android client to the backend, and write and run regression checks. She reviewed the UI in the emulator and provided screenshots of failures. In one example, accepting a medicine during a cabinet add opened the chat and asked medical questions. The first fix covered the cabinet entry point, but the search tab could still open the chat. The follow-up guarded the transition and added an emulator test for that second path.

Another correction concerned the general chat. An inventory listing after a symptom question made the saved medicine look like a recommendation. The implementation now uses the selected cabinets and explicit matches in the indications section, with a separate action for browsing the cabinet. This still needs wider testing on real leaflets and paraphrased or multi-symptom questions.

For a future iteration, the team could agree on navigation outcomes and expected answers before implementation, then turn those cases into regression tests. The agent accelerated iterations and test setup, while emulator checks and verified leaflet data were necessary to establish whether the result worked.
