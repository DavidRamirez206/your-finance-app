# YourFinanceApp — backend repository

Personal finance app for Android. This repository holds the shared business rules, the backend service,
the database script and the project documentation. The Android app lives in its own repository,
`your-finance-app-android`, and builds the `rules` module from here (ADR-0016).

## Layout

```
your-finance-app/
├── docs/                 requirements, specification and technical documentation
├── src/
│   ├── rules/            Gradle project :rules (shared library)
│   └── backend/          Gradle project :backend (Spring Boot service)
│       └── src/main/resources/db/data.sql   the database script
├── gradle/, gradlew, build.gradle.kts, settings.gradle.kts
├── .env.example          configuration names; the real .env is never committed
└── README.md
```

| Folder | Contents |
|---|---|
| [`src/rules/`](src/rules/README.md) | Business rules shared by the backend and the app: pure Kotlin, tests named after acceptance criteria (ADR-0007) |
| [`src/backend/`](src/backend/README.md) | Spring Boot service: commands, change feed, scheduled jobs, rates and push notifications |
| [`src/backend/src/main/resources/db/data.sql`](src/backend/src/main/resources/db/data.sql) | The only schema script: idempotent, applied to Supabase after every change (ADR-0022); how to run it: [`docs/03-technical/database.md`](docs/03-technical/database.md) |
| [`docs/01-elicitation/`](docs/01-elicitation/README.md) | Requirements catalog by domain, decisions, glossary, open questions, screen notes |
| [`docs/02-specification/`](docs/02-specification/README.md) | Specification by domain with acceptance criteria |
| [`docs/03-technical/`](docs/03-technical/README.md) | Architecture, data model, non-functional requirements, decision records (ADR) |

## Build and test

Java 21 and Docker (for the PostgreSQL container of the integration tests) are needed.

```bash
./gradlew :rules:test        # business rules
./gradlew :backend:test      # backend, against PostgreSQL 16 with data.sql applied twice
./gradlew :backend:bootRun --args='--spring.profiles.active=local'
```

Configuration and secrets are described in `.env.example`; `.env` and the Firebase service-account file
stay out of the repository (see [`src/backend/README.md`](src/backend/README.md)).

## Working conventions

- One branch per stage of work, `feature/<name>`, with Conventional Commits (`feat(cur): …`, `fix(sync): …`).
- Money is integer minor units; never binary floating point (ADR-0003).
- Every requirement, rule and test carries its id (`FR-…`, `BR-…`, `AC-…`), so coverage can be traced
  from the specification to the tests.
- Code coverage (ADR-0031): `./gradlew coverage` runs the tests of `rules` and `backend` (Docker needed)
  and writes `build/reports/jacoco/index.html`.
