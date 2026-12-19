# Documents

Copies of the project documents, exported between 16 and 19 December 2026. The live, editable
versions are the claude.ai docs and decks; these copies do not update themselves.

| File | What it is |
|---|---|
| `design-document.pdf` | Design document: algorithm design on Java Card, memory techniques, RAM/NVM prerequisites, KPIs, V1/V2 plan (with charts) |
| `design-document.md` | The same document as Markdown; its 4 charts are not included |
| `design-slides.pdf` | Slide deck of the design document, V1 and V2 |
| `countermeasure-catalogue.pdf` | Countermeasure catalogue for certification and lab evaluation (SC, FI, LG, SE IDs) |
| `countermeasure-catalogue.md` | The same catalogue as Markdown |
| `countermeasure-slides.pdf` | Slide deck of the catalogue, with the V1/V2/V2.1 split |
| `profiling-and-optimisation.pdf` | V1 Encaps profiling report: where the time goes, the changes made and their measured gains |
| `profiling-and-optimisation.md` | The same report as Markdown; its chart is not included |
| `code-structure.pdf` | Code structure and file guide: card folders (library, applet, V1/V2), host folders (tests, oracle, host tool, profiler), build tasks, scripts, outputs |
| `code-structure.md` | The same guide as Markdown; its repository map diagram is not included |
| `build-from-scratch.pdf` | Building the full environment from scratch: prerequisites, SDK, tests, CAP files, measurements, real card, verification, troubleshooting |
| `build-from-scratch.md` | The same guide as Markdown |
| `pq-suci-design.pdf` | Post-quantum 5G SUCI with ML-KEM-768 on the card, returned by GET IDENTITY: scheme, applet commands, V1/V2 security, SIDF on the host, tests, measured KPIs, implementation notes and plan status |
| `pq-suci-design.md` | The same document as Markdown; its flow diagram is not included |
| `test-and-coverage.pdf` | Test suite and code coverage: test environment, catalogue of every test, coverage method (JaCoCo and exact agent counts), results per class and build, analysis of the code not run, traceability of commands and countermeasures to tests, limits |
| `test-and-coverage.md` | The same document as Markdown; its coverage chart is not included |
| `coding-guidelines.pdf` | Coding guidelines for efficient and robust embedded and Java Card code: general embedded rules, Java Card platform, performance, RAM/NVM/stack budgets, robustness and security, build structure, testing, review checklist |
| `coding-guidelines.md` | The same document as Markdown |
| `code-review.pdf` | Review of the card code against the coding guidelines: the 10 findings fixed, the 7 deviations kept and why, the tests added, the measured impact, and what remains to check on a real card |
| `code-review.md` | The same review as Markdown |

The countermeasure IDs used in the source code comments (for example `[FI-03]`) are
the IDs defined in the catalogue.
