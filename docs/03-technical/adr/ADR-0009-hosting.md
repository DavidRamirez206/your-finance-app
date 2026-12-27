# ADR-0009 — Hosting for the beta

- **Status:** accepted; the hosting of the backend is superseded by ADR-0040 (Render)
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The beta must cost nothing and will have fewer than 20 active users. The backend is a Kotlin + Spring
Boot service (ADR-0007) that needs a place to run; PostgreSQL (ADR-0008) and the profile photos
(FR-AUT-014) need a host. Authentication and push run on Firebase's free allowances (ADR-0010,
ADR-0012).

## Decision drivers

- Zero cost during the beta; a hard cap on any accidental spending.
- Managed services over self-operated servers.
- Data must not expire or be deleted by the host.
- Short waits when the backend has been idle.

## Options considered

### Option 1 — Google Cloud Run (backend) + Supabase Free (PostgreSQL and file storage)

Cloud Run with request-based billing charges per request plus CPU and memory while requests are
processed, while instances start and while they shut down, rounded up to 100 ms; idle instances that
are not minimum instances are not charged. Free every month: 180,000 vCPU-seconds, 360,000 GiB-seconds
and 2 million requests. Supabase Free provides a Postgres database of up to 500 MB and 1 GB of file
storage; free projects pause after a week of inactivity and have no automatic backups.

- **Pros:** zero compute cost at beta volume; managed; Google account shared with Firebase.
- **Cons:** a billing account with a card is required; cold starts; backups are ours; 500 MB cap.

### Option 2 — Supabase only (database functions, cron, edge functions) + Firebase

- **Pros:** no card; no cold starts.
- **Cons:** server rules written in SQL besides Kotlin, losing the single rules module; a third language for edge functions.

### Option 3 — Render Free

- **Cons:** the service sleeps after 15 minutes and takes about a minute to wake; free databases expire 30 days after creation.

### Option 4 — Oracle Cloud Always Free virtual machine

- **Cons:** the team operates backups, security and updates.

## Decision

Option 1, chosen by the product owner. Supabase is used **only for PostgreSQL and for storing profile
photos**: no Supabase Auth or functions (authentication is Firebase, ADR-0010; business logic is the
Spring Boot backend, ADR-0007).

### Cloud Run configuration

| Setting | Value | Why |
|---|---|---|
| Billing | request-based | idle time between requests is not charged |
| Instance | 1 vCPU, 1 GiB | enough for Spring Boot at beta volume |
| Minimum instances | 0 | a warm minimum instance would cost about 13 USD a month |
| Maximum instances | 2 | limits the cost of a traffic spike or a bug |
| Startup CPU boost | on | shortens Java cold starts; the extra CPU is charged only during startup and the 10 s after |
| Keep-warm call | `GET /health` every 10 minutes from the scheduler | instances shut down after at most 15 idle minutes; idle time is not charged, so cold starts become rare at no cost |
| Image | built with Jib; lazy initialization; only the needed starters | shorter startup |
| Region | the same area as the Supabase project, closest to Colombia | low latency between backend and database |

- **Budget:** a spend cap budget of 1 USD on the project, which pauses the services if reached, and
  alerts at 50% and 80%.
- **Expected cost** at fewer than 20 active users (40 calls per user per day, 0.3 s per call): about
  24,000 requests, 7,200 vCPU-seconds (up to about 22,000 with cold starts) and 22,000 GiB-seconds a
  month, all within the free allowance; outbound traffic of about 0.12 GB to South America, about
  0.02 USD a month. The free CPU allowance lasts up to about 600,000 requests a month (around 500 active
  users).

### Scheduled jobs

A scheduler calls protected job endpoints every hour (reminders at each user's local hour, budget
checks, overdue debts, warranty reminders) and once a day (exchange rates), plus the keep-warm call.
These calls also keep the database active, avoiding Supabase's weekly pause.

### Database and files

- **Backups:** a nightly logical dump of the database, encrypted and kept 7 days, made by a scheduled CI
  job (ADR-0018), because the free plan has no automatic backups. NFR-DATA-003 is relaxed to this for the beta.
- **Database budget:** 500 MB is enough for the beta (transactions are small rows).
- **Files:** only profile photos, one per user, about 50 KB each (ADR-0020); 1 GB holds them with ample
  margin. Warranties carry no photos (DEC-060). Icons are part of the app and are not stored (ADR-0021).

### Emails

Verification, recovery and email-change emails are sent by Firebase Authentication from its default domain
(`noreply@<project-id>.firebaseapp.com`); a custom domain can be added to the templates later; optional emails
(summaries, news) are not sent during the beta, so no email provider is needed yet.

## Consequences

- **Positive:** no monthly cost beyond cents of outbound traffic; managed infrastructure; spending capped.
- **Negative / trade-offs:** a few seconds of wait when the backend wakes up despite the keep-warm call; migrating to paid plans when the beta grows.
- **Follow-up work:** measure real cold starts; consider native compilation or instance-based billing if traffic grows; review this ADR when the beta ends.

## References

- https://cloud.google.com/run/pricing
- https://docs.cloud.google.com/run/docs/configuring/billing-settings
- https://docs.cloud.google.com/run/docs/tips/java
- https://docs.cloud.google.com/billing/docs/how-to/budgets-spend-caps
- https://supabase.com/pricing
- https://render.com/docs/free

## Amendment accepted on 2026-12-08 (DEC-116)

- The chat keeps WebSocket connections open on Cloud Run (ADR-0028): request timeout 3,600 s, higher
  concurrency per instance, still at most 2 instances. An open socket keeps its instance billed, so the
  free tier holds only while time spent in open chats stays low; ADR-0019 alerts watch it.
