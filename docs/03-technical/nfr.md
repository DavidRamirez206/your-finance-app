# Non-functional requirements

> Quality attributes of the system. Each one has a fit criterion that says how it is verified.
> "Reference device" means a mid-range Android phone to be named in the testing ADR (ADR-0017);
> until then, a device with 4 GB of RAM released in the last three years.

## Summary

| ID | Title | Category | Priority | Status |
|---|---|---|---|---|
| NFR-UX-001 | Fluid animations | UX | must | confirmed |
| NFR-UX-002 | Opening animation | UX | must | confirmed |
| NFR-PERF-001 | Startup time | performance | must | assumed |
| NFR-PERF-002 | Search while typing | performance | must | assumed |
| NFR-PERF-003 | Progressive lists | performance | must | assumed |
| NFR-PERF-004 | Instant filters | performance | must | assumed |
| NFR-PERF-005 | Statistics response | performance | should | assumed |
| NFR-PERF-006 | First download | performance | should | assumed |
| NFR-REL-001 | No crash on appearance or language switch | reliability | must | confirmed |
| NFR-REL-002 | Crash-free sessions | reliability | must | assumed |
| NFR-OFFL-001 | Core operations offline | offline | must | confirmed |
| NFR-OFFL-002 | Upload after reconnection | offline | must | assumed |
| NFR-OFFL-003 | No data loss | offline, reliability | must | confirmed |
| NFR-DATA-001 | Balance integrity | data | must | confirmed |
| NFR-DATA-002 | Exact money | data | must | confirmed |
| NFR-DATA-003 | Backups | data | must | assumed |
| NFR-DATA-004 | Deletion completion | data, privacy | must | assumed |
| NFR-SEC-001 | Input validation on client and server | security | must | confirmed |
| NFR-SEC-002 | Generic authentication errors | security | must | confirmed |
| NFR-SEC-003 | Failed login limiting | security | should | assumed |
| NFR-SEC-004 | Transport and storage protection | security | must | assumed |
| NFR-SEC-005 | App lock | security | must | confirmed |
| NFR-PRIV-001 | No sensitive payment data | privacy | must | confirmed |
| NFR-PRIV-002 | Limited user discovery | privacy | must | confirmed |
| NFR-PRIV-003 | Hidden amounts everywhere | privacy | must | confirmed |
| NFR-I18N-001 | Complete bilingual content | i18n | must | confirmed |
| NFR-COMP-001 | Supported Android versions | compatibility | must | assumed |
| NFR-COMP-002 | Device sharing options | compatibility | must | confirmed |
| NFR-COMP-003 | Apps that have not been updated | compatibility | must | confirmed |
| NFR-AVAIL-001 | Backend availability | availability | should | assumed |
| NFR-OBS-001 | Crash and error reporting without personal data | observability | should | assumed |
| NFR-MAINT-001 | Shared rule implementation | maintainability | must | assumed |
| NFR-A11Y-001 | Basic accessibility | accessibility | should | assumed |
| NFR-A11Y-002 | Distinguishable chart colors | accessibility | must | assumed |

## NFR-UX-001 — Fluid animations

- **Statement:** Transitions and animations shall run without visible stutter.
- **Fit criterion:** On the reference device, release build, the 10 key flows (open app, open home, record an expense, open history, filter, open statistics, switch section, reorder a card, confirm a dialog, change theme) render at least 95% of frames within the display's frame budget (16.7 ms at 60 Hz), measured with the platform's frame metrics over 5 runs.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-029, UI-XCT-004, SRC L446
- **Related ADRs:** ADR-0006

## NFR-UX-002 — Opening animation

- **Statement:** The app shall show an animated opening, comparable in polish to Duolingo, that never delays use.
- **Fit criterion:** The animation lasts at most 1.5 s and can be dismissed by any touch; the home is interactive at the end of it.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** UI-XCT-004, SRC L446
- **Related ADRs:** ADR-0006

## NFR-PERF-001 — Startup time

- **Statement:** The app shall start quickly.
- **Fit criterion:** Cold start to an interactive home ≤ 2.0 s on the reference device (excluding the opening animation), median of 10 runs.
- **Priority:** must
- **Status:** assumed
- **Drivers:** UX expectation
- **Related ADRs:** ADR-0006

## NFR-PERF-002 — Search while typing

- **Statement:** Search results shall refresh while the user types.
- **Fit criterion:** Results update within 150 ms after the last keystroke (debounce included) with 10,000 transactions stored on the device.
- **Priority:** must
- **Status:** assumed
- **Drivers:** FR-XCT-003, SRC L450
- **Related ADRs:** ADR-0006, ADR-0008

## NFR-PERF-003 — Progressive lists

- **Statement:** Long lists (history, notifications, planned payments) shall load progressively.
- **Fit criterion:** First items visible within 300 ms; scrolling 1,000 items never shows an empty gap for more than 100 ms.
- **Priority:** must
- **Status:** assumed
- **Drivers:** FR-TRX-013, FR-NOT-001, SRC L64, L176
- **Related ADRs:** ADR-0006

## NFR-PERF-004 — Instant filters

- **Statement:** History filters shall apply instantly.
- **Fit criterion:** The list reflects a filter change within 200 ms with 10,000 transactions on the device.
- **Priority:** must
- **Status:** assumed
- **Drivers:** FR-TRX-022, SRC L84

## NFR-PERF-005 — Statistics response

- **Statement:** Statistics cards and gauges shall compute fast.
- **Fit criterion:** Any card for a 5-year period with 20,000 transactions renders within 1 s on the reference device.
- **Priority:** should
- **Status:** assumed
- **Drivers:** FR-STA-001, SRC L90
- **Related ADRs:** ADR-0014

## NFR-PERF-006 — First download

- **Statement:** The first download of an account on a phone shall end soon and shall tell how far it is.
- **Fit criterion:** With 2,000 transactions, a connection of 5 Mbit/s and 150 ms to the server and back, the whole account is on the phone and
  shown within 10 s of signing in, median of 5 runs. How much has arrived is told from the first rows on and never goes back.
- **Priority:** should
- **Status:** assumed
- **Drivers:** DEC-322, FR-AUT-017
- **Related ADRs:** ADR-0002, ADR-0046

## NFR-REL-001 — No crash on appearance or language switch

- **Statement:** Switching the appearance mode (also when the device switches it), theme, hide amounts or language shall never crash the app or lose data.
- **Fit criterion:** An automated test toggles each setting on every main screen, including with half-filled forms, with zero crashes and the form data intact.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** BR-SET-001, SRC L267-269, L448

## NFR-REL-002 — Crash-free sessions

- **Statement:** The app shall be stable in production.
- **Fit criterion:** ≥ 99.5% crash-free sessions over any 28-day period after launch.
- **Priority:** must
- **Status:** assumed
- **Drivers:** banking-like expectations (SRC L128)
- **Related ADRs:** ADR-0019

## NFR-OFFL-001 — Core operations offline

- **Statement:** Every operation not listed in BR-XCT-009 shall work without connectivity.
- **Fit criterion:** End-to-end tests in airplane mode cover recording, editing and deleting transactions, accounts, categories, tags, counterparties, debts, planned payments, budgets and goals, and reading every statistic.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-014, FR-XCT-005
- **Related ADRs:** ADR-0002

## NFR-OFFL-002 — Upload after reconnection

- **Statement:** Pending changes shall be uploaded promptly after connectivity returns.
- **Fit criterion:** With 100 pending changes, the queue starts within 10 s of reconnection and finishes within 60 s on a 4G connection.
- **Priority:** must
- **Status:** assumed
- **Drivers:** FR-XCT-006
- **Related ADRs:** ADR-0002

## NFR-OFFL-003 — No data loss

- **Statement:** A change confirmed by the user shall never be lost, even if the app is killed or the phone restarts before upload.
- **Fit criterion:** Killing the process at random points during 1,000 offline operations loses none of them.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-014
- **Related ADRs:** ADR-0002, ADR-0008

## NFR-DATA-001 — Balance integrity

- **Statement:** Every account balance shall always equal its initial balance plus its non-deleted transactions, on device and server.
- **Fit criterion:** A nightly server job recomputes all balances and reports zero differences; property-based tests of the rules (latest-transaction, bounds, transfers) find no counterexample in 10,000 random sequences.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** SRC L128, BR-TRX-009, BR-ACC-004
- **Related ADRs:** ADR-0002, ADR-0003, ADR-0008

## NFR-DATA-002 — Exact money

- **Statement:** Money shall never be stored or computed in binary floating point.
- **Fit criterion:** Static analysis rejects floating-point types for money; tests of BR-ACC-013/014 and BR-XCT-003 match the specification examples to the cent.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-007, CON-004
- **Related ADRs:** ADR-0003

## NFR-DATA-003 — Backups

- **Statement:** Server data shall be backed up.
- **Fit criterion:** Daily backups kept 30 days with point-in-time recovery; a restore drill every quarter succeeds within 4 hours.
- **Beta relaxation (ADR-0009):** nightly encrypted logical dump kept 7 days (profile photos are not backed up; users can upload them again), no point-in-time recovery; a restore drill before opening the beta succeeds within 4 hours.
- **Priority:** must
- **Status:** assumed
- **Drivers:** financial data
- **Related ADRs:** ADR-0009

## NFR-DATA-004 — Deletion completion

- **Statement:** Data deletion requested by the user shall be complete.
- **Fit criterion:** Deleted data disappears from the live database immediately and from backups when they expire (≤ 30 days); the privacy policy states this.
- **Priority:** must
- **Status:** assumed
- **Drivers:** FR-SET-009, FR-SET-010
- **Related ADRs:** ADR-0020

## NFR-SEC-001 — Input validation on client and server

- **Statement:** Every input shall be validated on the device and again on the server.
- **Fit criterion:** API tests send each field above its limit and with invalid formats; all are rejected with no stored change.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** SRC L444, FR-XCT-010, BR-XCT-008

## NFR-SEC-002 — Generic authentication errors

- **Statement:** Authentication responses shall not reveal whether an email exists.
- **Fit criterion:** Login, registration and password recovery return identical messages for registered and unregistered emails.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** BR-AUT-006, SRC L446
- **Related ADRs:** ADR-0010

## NFR-SEC-003 — Failed login limiting

- **Statement:** Repeated failed logins shall be slowed down.
- **Fit criterion:** After 5 failures for the same email within 15 minutes, further attempts are delayed or blocked for 15 minutes.
- **Priority:** should
- **Status:** assumed
- **Drivers:** DEC-023 (team recommendation)
- **Related ADRs:** ADR-0010

## NFR-SEC-004 — Transport and storage protection

- **Statement:** Data shall be protected in transit and at rest.
- **Fit criterion:** TLS 1.2+ only; server storage encrypted at rest; the device database is not readable by other apps and is excluded from unencrypted backups.
- **Priority:** must
- **Status:** assumed
- **Drivers:** financial data
- **Related ADRs:** ADR-0008, ADR-0011

## NFR-SEC-005 — App lock

- **Statement:** The app shall support PIN and fingerprint lock.
- **Fit criterion:** FR-SET-006 acceptance criteria pass; the PIN is never stored in clear.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** SRC L425
- **Related ADRs:** ADR-0011

## NFR-PRIV-001 — No sensitive payment data

- **Statement:** No sensitive payment data is collected.
- **Fit criterion:** Data model review shows no field for card numbers, security codes or bank credentials.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** CON-005

## NFR-PRIV-002 — Limited user discovery

- **Statement:** Users shall be discoverable only through the user search, which exposes only public profile fields and never financial data.
- **Fit criterion:** Only the search endpoint lists users; it returns photo, names, username and personal streak, 20 per page, at most 30 searches per minute per user, and never a user blocked either way (BR-SOC-001, BR-SOC-002). Until DEC-108, no endpoint listed users and exact lookups were limited to 30 per hour.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-027, DEC-108

## NFR-PRIV-003 — Hidden amounts everywhere

- **Statement:** With hide amounts on, no amount appears in the app, shared images or push notifications.
- **Fit criterion:** Screenshot tests of every main screen and every notification template with hide amounts on contain no digits of amounts.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** BR-SET-002, DEC-028

## NFR-I18N-001 — Complete bilingual content

- **Statement:** Every text, default data and notification exists in English and Spanish.
- **Fit criterion:** A build check fails if any string resource lacks a translation; date and number formats follow the user's settings.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** FR-XCT-009
- **Related ADRs:** ADR-0013

## NFR-COMP-001 — Supported Android versions

- **Statement:** The app shall run on a wide share of active Android phones.
- **Fit criterion:** Minimum Android 8.0 (API 26); tested on the lowest supported version and the latest release.
- **Priority:** must
- **Status:** assumed
- **Drivers:** CON-001
- **Related ADRs:** ADR-0006

## NFR-COMP-002 — Device sharing options

- **Statement:** Card images shall be shareable through any app offered by the device.
- **Fit criterion:** Sharing uses the system share sheet; tested with at least a messaging app, email and image gallery saving.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** FR-XCT-004
- **Related ADRs:** ADR-0015

## NFR-COMP-003 — Apps that have not been updated

- **Statement:** The backend shall keep accepting the changes sent by the last released version of the app.
- **Fit criterion:** Before a release, the flows between two devices (`TwoPhonesTest`) of the last released app pass against the new backend and its database.
- **Priority:** must
- **Status:** confirmed
- **Drivers:** DEC-294
- **Related ADRs:** ADR-0002, ADR-0018

## NFR-AVAIL-001 — Backend availability

- **Statement:** The backend shall be available for sync and online-only operations.
- **Fit criterion:** ≥ 99.5% monthly availability of the API; offline mode covers outages for core use.
- **Beta relaxation (ADR-0009):** best effort on free tiers; a wake-up delay of a few seconds after idle periods is acceptable because sync runs in the background.
- **Priority:** should
- **Status:** assumed
- **Drivers:** CON-002
- **Related ADRs:** ADR-0009

## NFR-OBS-001 — Crash and error reporting without personal data

- **Statement:** Crashes and server errors shall be reported for diagnosis without personal or financial data.
- **Fit criterion:** Reports contain no amounts, names, notes or emails (checked by automated scrubbing tests).
- **Priority:** should
- **Status:** assumed
- **Drivers:** NFR-REL-002, CON-005
- **Related ADRs:** ADR-0019

## NFR-MAINT-001 — Shared rule implementation

- **Statement:** Business rules that run both offline on the device and on the server shall have a single implementation.
- **Fit criterion:** The rules listed in ADR-0007 (expression evaluation, amortization, periods, latest-transaction and bound checks) live in one shared module used by app and backend; the specification's acceptance criteria run against it once.
- **Priority:** must
- **Status:** assumed
- **Drivers:** BR-XCT-008, NFR-DATA-001
- **Related ADRs:** ADR-0007, ADR-0016

## NFR-A11Y-001 — Basic accessibility

- **Statement:** The app shall be usable with common accessibility settings.
- **Fit criterion:** Supports font scaling up to 200% without clipped text on main screens; every actionable element has a content description; touch targets ≥ 48 dp; contrast ≥ 4.5:1 for text, except semibold text on user-chosen colors, which follows BR-XCT-016 (≥ 3:1).
- **Priority:** should
- **Status:** assumed
- **Drivers:** good practice
- **Related ADRs:** ADR-0006

## NFR-A11Y-002 — Distinguishable chart colors

- **Statement:** Series colors of both themes, in light and dark mode, shall be distinguishable by people with common color blindness and by everyone else.
- **Fit criterion:** For each palette and mode, neighboring series colors differ by ΔE ≥ 8 (OKLab ×100) under simulated protanopia and deuteranopia and ≥ 15 under normal vision; marks reach 3:1 contrast against the surface or carry visible labels; every chart with two or more series has a legend.
- **Priority:** must
- **Status:** assumed
- **Drivers:** BR-SET-010, DEC-065
- **Related ADRs:** ADR-0006
