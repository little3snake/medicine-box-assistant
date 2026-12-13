# Web photos: sources and licences

These six photos were taken from **Wikimedia Commons** through its public API (identifying User-Agent, one request
every 1-2 seconds, 15 candidates fetched, 11 of them checked by eye, 6 kept). Each is published under an open licence that allows reuse with
attribution. They are **not our own photos**. Files here are the 1280-px-wide versions served by Commons (resized by
Commons, not edited by us). The licences apply to these image files only, not to the rest of the repository.

| File | Product on the pack | Commons page | Author | Licence |
|---|---|---|---|---|
| `ru-citramon-p-01.jpg` | Цитрамон П | [File:ЦИТРАМОН П.jpg](https://commons.wikimedia.org/wiki/File:%D0%A6%D0%98%D0%A2%D0%A0%D0%90%D0%9C%D0%9E%D0%9D_%D0%9F.jpg) | Schekinov Alexey Victorovich | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0) |
| `ru-mukaltin-01.jpg` | Мукалтин | [File:Мукалтин.jpg](https://commons.wikimedia.org/wiki/File:%D0%9C%D1%83%D0%BA%D0%B0%D0%BB%D1%82%D0%B8%D0%BD.jpg) | Schekinov Alexey Victorovich | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0) |
| `ru-validol-blister-01.jpg` | Валидол | [File:Валидол.jpg](https://commons.wikimedia.org/wiki/File:%D0%92%D0%B0%D0%BB%D0%B8%D0%B4%D0%BE%D0%BB.jpg) | Schekinov Alexey Victorovich | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0) |
| `ru-validol-blister-02.jpg` | Валидол | [File:ВАЛИДОЛ ( 2 ).jpg](https://commons.wikimedia.org/wiki/File:%D0%92%D0%90%D0%9B%D0%98%D0%94%D0%9E%D0%9B_(_2_).jpg) | Schekinov Alexey Victorovich | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0) |
| `ru-korvalol-01.jpg` | Корвалол | [File:Корвалол.jpg](https://commons.wikimedia.org/wiki/File:%D0%9A%D0%BE%D1%80%D0%B2%D0%B0%D0%BB%D0%BE%D0%BB.jpg) | BarbariSka88 | [CC0](http://creativecommons.org/publicdomain/zero/1.0/deed.en) |
| `ru-korvalol-02.jpg` | Корвалол | [File:КОРВАЛОЛ.jpg](https://commons.wikimedia.org/wiki/File:%D0%9A%D0%9E%D0%A0%D0%92%D0%90%D0%9B%D0%9E%D0%9B.jpg) | Schekinov Alexey Victorovich | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0) |

## What these photos are and are not
- All four products are **Russian-registered** (labels in Russian). None is in our catalogue, and none is
  a Kazakhstan-market product, so they say nothing about Kazakh packaging.
- They are clean, well-lit photos, much easier than a hand-held phone photo. Treat accuracy on them as an
  optimistic upper bound, never as the headline result.
- Expected result for every case is `expected: null`: the product is not in the catalogue, so a confident match
  would be a wrong match (the worst error in AGENTS.md rule 6).
- `expectedFields` hold only text that was clearly legible on the pack, read by the coding agent. They are
  marked `reviewed: false`. Fields that were hard to read (e.g. the exact spelling of a manufacturer) were left out.
- The same product always sits in the same split (so a product is never in both tune and heldout).
- Other candidates were dropped on purpose: Ukrainian, Finnish, Czech, English or French packs (out of our
  Russian-only scope) and photos not checked by eye.
