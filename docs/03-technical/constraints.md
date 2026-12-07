# Constraints

> Conditions the solution must respect. They are given, not decided.

| ID | Constraint | Origin | Drivers |
|---|---|---|---|
| CON-001 | The client app targets Android phones only for now. | team | DEC-029, ADR-0001 |
| CON-002 | The app works offline-first: core operations without connectivity, synchronized later through a backend. | team | DEC-014, FR-XCT-005 |
| CON-003 | Transaction date and time are set by the system, never by the user; times stored in UTC, shown in the device time zone. | client, team | FR-TRX-010, DEC-010, DEC-059 |
| CON-004 | Every currency uses two decimal places; one amount is at most 999,999,999.99 while totals may exceed it. | client, team | BR-TRX-001, DEC-007 |
| CON-005 | No sensitive payment data (full card numbers, security codes, bank credentials) is requested or stored. | client | FR-ACC-011 |
| CON-006 | Login requires a verified email; wrong credentials never reveal which part failed. | client | FR-AUT-002, BR-AUT-006 |
| CON-007 | The app opens in English and offers Spanish, switchable before and after login, without crashes. | client | FR-XCT-009, FR-AUT-011 |
| CON-008 | Very fluid animations, comparable to Duolingo, are mandatory. | client | DEC-029, NFR-UX-001 |
| CON-009 | Exchange rates come from an external provider; Google offers no public exchange-rate API. | team | DEC-005, ADR-0005 |
| CON-010 | The server is the authority on data; every change is re-validated by it, including those made offline. | team | BR-XCT-008 |
| CON-011 | Users can delete all their data or their whole profile from the app. | client | FR-SET-009, FR-SET-010 |
| CON-012 | Group sharing ships in a release after the core app. | team | DEC-057 |
