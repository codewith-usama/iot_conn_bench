tools: {"cloc": "2.12", "detekt": "1.23.8", "pmd": "PMD 7.30.0 (c07be4e769c304d9bfc58ab9f24daa92d0c5cf4f, 2026-11-27T07:56:20Z)"}
| metric | (a) single-path x3 | (b) ad hoc multipath | (c) abstraction slice |
|---|---:|---:|---:|
| Kotlin files (main) | 3 | 1 | 14 |
| Non-comment LOC, main (cloc) | 372 | 330 | 1937 |
| Non-comment LOC, tests (cloc) | 63 | 38 | 90 |
| Logical LOC (detekt lloc) | 277 | 256 | 1510 |
| Cyclomatic complexity, total (detekt mcc) | 99 | 92 | 487 |
| Functions | 32 | 26 | 132 |
| mcc per function, mean / max | 3.09 / 13 | 3.54 / 13 | 3.68 / 24 |
| Cognitive complexity, total (detekt) | 50 | 53 | 362 |
| Clone groups / duplicated lines (CPD, 50 tokens) | 1 / 15 | 1 / 5 | 1 / 6 |
| Gradle artifacts | 3 | 3 | 3 |
| External packages imported | 18 | 18 | 20 |
| Public types | 17 | 7 | 65 |
| Public members (all / excl. data-class boilerplate) | 146 / 90 | 72 / 46 | 603 / 391 |
| JVM unit tests (pass) | 12 (12) | 9 (9) | 9 (9) |
| Own-code dex bytes (d8 --release, no deps) | 81324 | 61616 | 252020 |
