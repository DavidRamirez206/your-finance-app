# Acceptance criteria coverage

Generated from the specification and the tests of both repositories; do not edit by hand.
A criterion is covered when at least one test carries its id in its name.

**Total:** 747 of 797 criteria covered (94 %).

| Domain | Status | Covered | Total | % |
|---|---|---:|---:|---:|
| ACC | specified | 88 | 94 | 94 % |
| AUT | built | 57 | 57 | 100 % |
| BUD | built | 22 | 22 | 100 % |
| CAT | built | 34 | 34 | 100 % |
| CHT | specified | 22 | 22 | 100 % |
| CPT | built | 14 | 14 | 100 % |
| CUR | built | 17 | 17 | 100 % |
| DBT | built | 51 | 51 | 100 % |
| GOL | built | 22 | 22 | 100 % |
| GRP | built | 26 | 26 | 100 % |
| HOM | specified | 20 | 25 | 80 % |
| NOT | specified | 16 | 16 | 100 % |
| PLN | specified | 52 | 55 | 95 % |
| SET | specified | 23 | 31 | 74 % |
| SHP | built | 22 | 22 | 100 % |
| SHR | built | 26 | 26 | 100 % |
| SOC | specified | 27 | 28 | 96 % |
| STA | specified | 41 | 46 | 89 % |
| STK | specified | 0 | 10 | 0 % |
| TAG | built | 15 | 15 | 100 % |
| TRX | built | 102 | 102 | 100 % |
| WAR | built | 8 | 8 | 100 % |
| XCT | specified | 42 | 54 | 78 % |

## Criteria without a test

### ACC (specified) — 6 missing

AC-ACC-001-11, AC-ACC-002-01, AC-ACC-008-03, AC-ACC-009-06, AC-ACC-010-04, AC-ACC-011-04

### HOM (specified) — 5 missing

AC-HOM-001-01, AC-HOM-002-02, AC-HOM-005-02, AC-HOM-013-01, AC-HOM-014-02

### PLN (specified) — 3 missing

AC-PLN-001-08, AC-PLN-003-04, AC-PLN-004-02

### SET (specified) — 8 missing

AC-SET-001-01, AC-SET-002-03, AC-SET-002-05, AC-SET-003-01, AC-SET-003-02, AC-SET-003-04, AC-SET-007-01, AC-SET-011-01

### SOC (specified) — 1 missing

AC-SOC-002-01

### STA (specified) — 5 missing

AC-STA-001-01, AC-STA-001-02, AC-STA-002-01, AC-STA-002-02, AC-STA-003-01

### STK (specified) — 10 missing

AC-STK-001-01, AC-STK-001-02, AC-STK-001-03, AC-STK-001-04, AC-STK-001-05, AC-STK-002-01, AC-STK-002-02, AC-STK-002-03, AC-STK-002-04, AC-STK-002-05

### XCT (specified) — 12 missing

AC-XCT-001-04, AC-XCT-002-01, AC-XCT-002-02, AC-XCT-004-01, AC-XCT-004-02, AC-XCT-005-02, AC-XCT-008-01, AC-XCT-008-02, AC-XCT-009-01, AC-XCT-009-02, AC-XCT-010-01, AC-XCT-011-01

## Criteria pending for a stated reason

From `ac-pending.md`; each one leaves this list when a test carries its id.

- AC-STA-001-01 — Opening the statistics area on a section is a matter of the screens (phase 6).
- AC-STA-001-02 — The same: navigation of the statistics area, with the screens (phase 6).
- AC-STA-002-01 — Sharing a statistics card as an image waits for the screens (phase 6).
- AC-STA-002-02 — The same: the shared image, with the screens (phase 6).
- AC-STA-003-01 — The explanation texts of each gauge are written with the screens (phase 6).
- AC-HOM-001-01 — Moving between the two sections of the home is a matter of the screens (phase 6); budgets and goals are already computed.
- AC-HOM-002-02 — The actions offered on a fixed card are a matter of the screens (phase 6); fixed cards are not part of the stored layout, so they can never be removed or moved.
- AC-HOM-005-02 — Declining the confirmation happens on the screens (phase 6, BR-XCT-010).
- AC-HOM-013-01 — Sharing a card as an image waits for the screens (phase 6).
- AC-HOM-014-02 — Opening a statistics section from a gauge is navigation, with the screens (phase 6).
