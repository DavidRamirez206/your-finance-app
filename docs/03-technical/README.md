# Technical design

Technical decisions for YourFinanceApp, built on the requirements in `../01-elicitation/` and the
specification in `../02-specification/`.

| File | Content |
|---|---|
| `constraints.md` | Constraints CON-001 to CON-012 |
| `nfr.md` | 33 non-functional requirements with fit criteria (two relaxed for the beta) |
| [`ac-coverage.md`](ac-coverage.md) | Acceptance criteria covered by tests, per domain. Generated at the end of each stage of work; never edited by hand. |
| [`ac-pending.md`](ac-pending.md) | Criteria left without a test on purpose, each with its reason; the coverage report lists them. |
| `adr/` | Architecture decision records |
| `architecture.md` | System context, containers, API, command catalog, key flows |
| `data-model.md` | Logical model, PostgreSQL tables, invariant enforcement, retention |
| [`database.md`](database.md) | How to run the database script and how the backend uses its roles |
| [`security-and-errors.md`](security-and-errors.md) | Security controls and error handling of the backend and the app |
| `../../src/backend/src/main/resources/db/data.sql` | Implementation of the data model for Supabase (ADR-0022) |
| `icon-catalog.md` | Icon keys with their feminine versions, category icon themes and default category icons |
| `icon-sources.md` | Where each icon key's drawable comes from: Tabler icon or drawn, and how the feminine versions are made |

## Stack summary

Android only, Kotlin + Jetpack Compose (Room, WorkManager); Kotlin + Spring Boot backend; a shared
pure-Kotlin rules module; PostgreSQL; offline-first sync through an outbox and a change feed; Firebase
Authentication and Cloud Messaging; Frankfurter exchange rates; Render (ADR-0040) + Supabase Free (database and
profile photos) for the beta; icons bundled in the app; two repositories, backend and Android app.

Phase 4 is closed: every decision record is accepted. ADR-0027 to ADR-0030 (sharing, chat, events) and ADR-0031 (code coverage) were accepted on 2026-12-08.

## Decision records

| ADR | Title | Status |
|---|---|---|
| ADR-0001 | Target platform | accepted |
| ADR-0002 | Offline-first synchronization | accepted |
| ADR-0003 | Money representation | accepted |
| ADR-0004 | Time handling | accepted |
| ADR-0005 | Exchange-rate provider | accepted |
| ADR-0006 | Android client framework | accepted |
| ADR-0007 | Backend architecture and language | accepted |
| ADR-0008 | Databases | accepted |
| ADR-0009 | Hosting for the beta | accepted |
| ADR-0010 | Authentication and identity | accepted |
| ADR-0011 | App lock and local data protection | accepted |
| ADR-0012 | Notifications and email | accepted |
| ADR-0013 | Internationalization | accepted |
| ADR-0014 | Statistics computation | accepted |
| ADR-0015 | Share a card as an image | accepted |
| ADR-0016 | Repository structure | accepted |
| ADR-0017 | Testing strategy | accepted |
| ADR-0018 | Continuous integration and delivery | accepted |
| ADR-0019 | Observability | accepted |
| ADR-0020 | Data deletion and profile photo storage | accepted |
| ADR-0021 | Icons | accepted |
| ADR-0022 | Database access and row level security | accepted |
| ADR-0023 | Authentication of scheduled job calls | accepted |
| ADR-0024 | Occurrences of planned payments | accepted |
| ADR-0025 | Recent sign-in for deletions | accepted |
| ADR-0026 | Password recovery through the backend | accepted |
| ADR-0027 | Joint accounts | accepted |
| ADR-0028 | Real time for the chat | superseded (DEC-217) |
| ADR-0029 | Domain events, notifications and change notices | accepted |
| ADR-0030 | Generic sharing: memberships and invitations | accepted |
| ADR-0031 | Code coverage with JaCoCo | accepted |
| ADR-0032 | UI foundation: Material 3 with an own theme | accepted |
| ADR-0033 | Motion with Compose, Lottie for celebrations | accepted |
| ADR-0034 | Sounds and haptics | accepted |
| ADR-0035 | Icon sets | accepted |
| ADR-0036 | Screen navigation | accepted |
| ADR-0037 | Sounds in silent and vibrate mode | accepted |
| ADR-0038 | Exchange rates fetched by the backend every 8 hours | accepted |
| ADR-0039 | Change notices over a live socket while the app is open | accepted |
| ADR-0040 | Backend on Render | accepted |
| ADR-0041 | Widgets of the phone's home screen | accepted |
| ADR-0042 | The CI updates the database before each deployment | accepted |
| ADR-0043 | The backend runs its own scheduled jobs | proposed |
| ADR-0044 | The phone raises its own notifications too | proposed |
| ADR-0045 | Standard versions of the app | accepted |
| ADR-0046 | The local database opens with its key | proposed |

Totals: 42 accepted, 2 proposed.

## Code coverage pending until the real services exist

`./gradlew coverage` measures every class (ADR-0031). The adapters below talk to Firebase itself; the
tests run against local fakes of the same interfaces (`FakeTokenVerifier`, `FakeIdentityDirectory`,
`FakeIdentityAccounts`, `FakePushSender`), so the code of these adapters is never run by a test. They
stay counted as not covered, and get integration tests once a Firebase project for tests exists.

| Class | File | What it does |
|---|---|---|
| `FirebaseTokenVerifier` | `common/security/TokenVerifier.kt` | Verifies the ID token of each request |
| `FirebaseApps` | `common/firebase/FirebaseApps.kt` | Starts the Firebase Admin SDK from `GOOGLE_APPLICATION_CREDENTIALS` |
| `FirebaseIdentityDirectory` | `profile/infrastructure/PasswordRecovery.kt` | Finds the sign-in methods of an email and sends the recovery email |
| `FirebaseIdentityAccounts` | `settings/infrastructure/AccountDeletionController.kt` | Deletes the user from Firebase Authentication |
| `FcmPushSender` | `notifications/infrastructure/FcmPushSender.kt` | Sends data messages through Firebase Cloud Messaging |

## Pending after the beta preparation

- Tests of the Firebase adapters (`FirebaseIdentity`, `FirebasePushIdentity`, `PushService` in the app;
  `FirebaseTokenVerifier`, `FcmPushSender` in the backend). When taken up again, the Firebase Local
  Emulator Suite with a `demo-…` project id runs them without a real project or credentials.
