# Source coverage

> Maps every non-empty line range of the client meeting notes to the items it produced,
> or to the reason it produced none. Used to prove that nothing in the source was skipped.

| Lines | Domain | Items | Notes |
|---|---|---|---|
| L1 | HOM, XCT | FR-HOM-013, FR-XCT-004, BR-XCT-011 | most of the app is made of cards; sharing a card renders it as an image |
| L3-7 | HOM | FR-HOM-001, UI-HOM-001 | home sections |
| L9-10 | HOM | FR-HOM-002, FR-HOM-003, FR-HOM-004, UI-HOM-002 | card list; gauges card missing from it (DEC-039) |
| L12 | HOM | — | ignored: heading ("detail of each card") |
| L13-14 | HOM, ACC | FR-HOM-007, FR-HOM-008, BR-HOM-001, FR-ACC-007, UI-HOM-003, UI-ACC-004 | accounts card and account selection |
| L16 | HOM | UI-HOM-003 | chip layout |
| L18 | ACC | FR-ACC-008, BR-ACC-017, UI-ACC-001 | account detail and 30-day chart |
| L20 | ACC, TRX | FR-ACC-008, BR-TRX-016, UI-ACC-001 | latest 5 transactions and filtered history |
| L22-26 | ACC | FR-ACC-001, UI-ACC-002 | new account form and its sections |
| L28 | ACC | FR-ACC-001, BR-ACC-001, BR-ACC-002, BR-ACC-003 | main fields; description limit changed by DEC-034; initial balance by DEC-045 |
| L30 | ACC | — | ignored: heading ("clarifications on the main section") |
| L32 | XCT | FR-XCT-001, FR-XCT-002, BR-XCT-001, BR-XCT-002, UI-XCT-001 | calculator for amounts |
| L34 | CUR | FR-CUR-002, FR-CUR-003, BR-CUR-003, UI-CUR-001, Q-CUR-002 | default currencies and data loaded when adding one |
| L36-45 | ACC | FR-ACC-003, UI-ACC-003 | color selection; L37-45 is reference material about color pickers, summarized in UI-ACC-003 |
| L47 | ACC | FR-ACC-002 | account types |
| L49-53 | ACC | FR-ACC-004, FR-ACC-005, BR-ACC-006, BR-ACC-007 | balance alerts (DEC-004) |
| L55-56 | ACC | FR-ACC-006 | exclude from statistics |
| L58 | XCT | FR-XCT-008, UI-ACC-002 | short description per item |
| L60 | ACC, XCT | BR-ACC-001, BR-ACC-002, FR-XCT-002, BR-XCT-010 | required fields, confirmations, unique account names |
| L62-63 | HOM | FR-HOM-005, FR-HOM-010, FR-HOM-013, BR-HOM-003, UI-HOM-004 | latest transactions card |
| L64 | TRX, XCT | FR-TRX-013, FR-TRX-014, FR-TRX-015, FR-TRX-016, BR-XCT-012, UI-TRX-001, UI-XCT-006 | history, search, options |
| L66 | TRX | FR-TRX-013, UI-TRX-002 | history item |
| L68-70 | TRX | UI-TRX-003 | filter panel |
| L72 | TRX | FR-TRX-017 | rolling presets |
| L74 | TRX | FR-TRX-018, BR-TRX-020 | calendar navigation |
| L76 | TRX | FR-TRX-019, BR-TRX-019 | custom range |
| L78-80 | TRX | FR-TRX-020, UI-TRX-003 | account filter |
| L82 | TRX | FR-TRX-021, BR-TRX-021 | kind filter; "unknown" removed (DEC-031) |
| L84 | TRX | FR-TRX-022 | combined, immediate filters |
| L86-88 | HOM, CUR | FR-HOM-009, FR-CUR-001 | spending breakdown in local currency |
| L90 | HOM | FR-HOM-005, FR-HOM-012, BR-HOM-002, UI-HOM-004 | card settings |
| L92-93 | HOM, PLN | FR-HOM-011, FR-PLN-002, UI-HOM-004 | upcoming planned payments card |
| L95-99 | TRX | FR-TRX-001, FR-TRX-002, FR-TRX-003, UI-HOM-008, UI-TRX-004 | new transaction |
| L101 | TRX | BR-TRX-001, UI-TRX-004 | amount and its maximum |
| L103 | TRX | FR-TRX-011, BR-TRX-003 | account types per transaction type (DEC-011) |
| L105-107 | CAT | FR-CAT-007, UI-CAT-001 | category picker |
| L109 | TRX, CUR | FR-TRX-003, BR-TRX-004, FR-CUR-005 | transfer |
| L111 | TRX | FR-TRX-004, UI-TRX-005 | calculator keypad and details |
| L113 | TRX | FR-TRX-005 | note |
| L114 | TRX, TAG, XCT | FR-TRX-006, BR-TRX-006, FR-TAG-001, FR-TAG-002, FR-TAG-005, FR-XCT-002, UI-TAG-001 | tags and confirmations |
| L115 | TRX, CPT | FR-TRX-007, FR-CPT-001, FR-CPT-002, BR-CPT-002, UI-CPT-001 | payer and payee |
| L116 | TRX | FR-TRX-010, BR-TRX-007 | timestamp set by the system |
| L117 | TRX | FR-TRX-008, BR-TRX-005, Q-TRX-001 | payment methods; "promise of payment" removed (DEC-042) |
| L118 | TRX, WAR | FR-TRX-009, FR-WAR-001, BR-WAR-001, UI-WAR-001 | warranty months |
| L119 | TRX | — | ignored: transaction status removed (DEC-030) |
| L121 | HOM | FR-HOM-006, UI-HOM-005 | reorder cards |
| L123 | HOM, STA | FR-HOM-002, FR-HOM-014, FR-STA-022, BR-STA-014, UI-HOM-007, Q-STA-002 | gauges card (DEC-012, DEC-032, DEC-039) |
| L125-128 | TRX, ACC | BR-TRX-009, BR-TRX-010, BR-ACC-004 | latest-transaction rule; no negative balances (DEC-001, DEC-002) |
| L130 | ACC | BR-ACC-005, FR-ACC-013 | per-account check; overall balance |
| L132-136 | HOM, BUD, GOL | FR-HOM-001, FR-BUD-001, FR-BUD-002, FR-GOL-002, UI-HOM-001, UI-HOM-006 | budgets and goals section |
| L138-160 | BUD | FR-BUD-001, FR-BUD-006, FR-BUD-007, BR-BUD-001, BR-BUD-002, BR-BUD-003, BR-BUD-006, BR-BUD-007, UI-BUD-001 | budget form ("none" period removed, DEC-038) |
| L162-172 | GOL | FR-GOL-001, BR-GOL-001, BR-GOL-003, BR-GOL-004, UI-GOL-001 | goal form (DEC-025) |
| L174 | NOT, XCT | FR-NOT-002, UI-XCT-002 | toolbar and unread indicator |
| L176-178 | NOT | FR-NOT-001, FR-NOT-003, FR-NOT-005, BR-NOT-001, UI-NOT-001, FR-XCT-006 | inbox and notification types; "unconfirmed transactions" (DEC-013) |
| L180-185 | AUT, ACC, XCT | FR-AUT-010, FR-ACC-007, UI-XCT-003 | side menu |
| L186 | DBT | BR-DBT-001, UI-DBT-001 | debts are transactions |
| L187-188 | DBT | FR-DBT-004, FR-DBT-005, BR-DBT-003, BR-DBT-008 | active debts and debt records; server time by country superseded by DEC-010 |
| L189 | DBT | FR-DBT-006 | closed debts |
| L190-191 | DBT | FR-DBT-001, FR-DBT-002, FR-DBT-007, BR-DBT-005, BR-DBT-007, BR-DBT-009 | lending and borrowing |
| L192 | DBT, ACC, TRX | FR-DBT-003, FR-ACC-011, FR-TRX-028, FR-TRX-029 | bank loans and credit cards (DEC-037, DEC-044, DEC-046) |
| L193 | DBT | BR-DBT-002 | debts are neutral to wealth |
| L194 | TRX | FR-TRX-023, BR-TRX-016 | filter persistence |
| L195 | STA, HOM | FR-STA-001, FR-STA-002, FR-STA-021, FR-STA-023, BR-HOM-005, UI-STA-001, Q-STA-001 | statistics area; "assets" proposal (DEC-016) |
| L196-199 | STA | FR-STA-004, FR-STA-005, FR-STA-006 | balance section |
| L200-203 | STA | FR-STA-007, FR-STA-008, FR-STA-009, BR-STA-005, Q-STA-003 | outlook section |
| L204-207 | STA, XCT | FR-STA-010, FR-STA-011, FR-STA-012, FR-STA-003, FR-XCT-008 | cash flow section and explanations |
| L208-210 | STA | FR-STA-013, FR-STA-014 | spending section |
| L211-215 | STA | FR-STA-015, FR-STA-016, FR-STA-017, FR-STA-018 | credit section |
| L216-225 | STA | FR-STA-019, FR-STA-020 | reports; "unknown income" removed (DEC-043) |
| L227 | HOM | FR-HOM-004 | add/remove card from the home |
| L229-258 | PLN | FR-PLN-001, FR-PLN-002, FR-PLN-006, FR-PLN-007, BR-PLN-001 to BR-PLN-006, UI-PLN-001 | planned payment form and recurrence |
| L260 | PLN | FR-PLN-003, FR-PLN-004, BR-PLN-008 | editing and deleting planned payments (DEC-021) |
| L262 | BUD | FR-BUD-002 | budgets screen |
| L263 | GOL | FR-GOL-002 | goals screen |
| L264 | SHP | FR-SHP-001 to FR-SHP-009 | shopping lists (DEC-040) |
| L265 | WAR | FR-WAR-002 | warranties list (DEC-016) |
| L266 | GRP | FR-GRP-001 to FR-GRP-007 | group sharing proposal (DEC-016) |
| L267 | SET | FR-SET-001 | dark mode |
| L268 | SET | FR-SET-002 | theme (DEC-009) |
| L269 | SET | FR-SET-003 | hide amounts |
| L270-271 | SET | UI-SET-001 | settings heading |
| L272-277 | AUT | FR-AUT-006, FR-AUT-007, FR-AUT-008, FR-AUT-009, FR-AUT-010, FR-AUT-011 | user profile |
| L278 | ACC | FR-ACC-007, FR-ACC-009, FR-ACC-010 | manage accounts |
| L279-296 | CAT | FR-CAT-001, FR-CAT-004, FR-CAT-005, BR-CAT-001, UI-CAT-002 | categories, nature, "show" switch, Food & drinks |
| L297-298 | CAT | — | ignored: junk entries "awsaas" and "sas" (DEC-015) |
| L299-419 | CAT | FR-CAT-001, FR-CAT-008 | default catalog; empty bullets ignored (DEC-015) |
| L420 | TAG | FR-TAG-002, FR-TAG-003, FR-TAG-004 | manage tags |
| L422 | SET | UI-SET-001 | "other settings" heading |
| L424 | NOT | FR-NOT-003 | notification settings |
| L425 | SET | FR-SET-006 | app lock |
| L426-428 | SET | FR-SET-004, FR-SET-005, UI-SET-002 | advanced settings (DEC-019, DEC-022) |
| L429-432 | SET | FR-SET-007 | legal documents |
| L434-436 | SET | FR-SET-008 | email and messages opt-out (DEC-041) |
| L438-441 | SET | FR-SET-009, FR-SET-010 | data deletion (DEC-017) |
| L442 | SET | FR-SET-011 | about |
| L444 | AUT, XCT | FR-AUT-001, BR-AUT-001, BR-AUT-002, BR-AUT-003, BR-AUT-004, FR-XCT-010 | registration and input validation; "login" here means registration |
| L446 | AUT, XCT | FR-AUT-002, FR-AUT-003, FR-AUT-004, FR-AUT-005, BR-AUT-006, UI-AUT-001, UI-AUT-002, UI-XCT-004 | verification, login, recovery, generic errors, animations |
| L448 | AUT, XCT | FR-AUT-011, FR-XCT-009 | English by default, Spanish from login |
| L450 | XCT | FR-XCT-003, BR-XCT-012 | search while typing |
