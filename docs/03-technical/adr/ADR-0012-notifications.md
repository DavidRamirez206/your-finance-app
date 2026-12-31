# ADR-0012 — Notifications and email

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

Push notifications for alerts and reminders on every signed-in device (FR-NOT-004), an inbox, and
transactional and optional emails (FR-SET-008). Reminders must fire once even with several devices.

## Decision drivers

- FR-NOT-001 to FR-NOT-005, BR-NOT-002, BR-SET-006, NFR-PRIV-003.

## Options considered

### Option 1 — Server-side scheduling + Firebase Cloud Messaging + transactional email service

The backend owns every scheduled check (reminders, overdue debts, budget projections at day change,
warranty reminders, app usage reminder at 20:00 in each user's time zone), writes the inbox entry and
sends the push through Firebase Cloud Messaging to each registered device. Emails go through a
transactional email service.

- **Pros:** one notification per event across devices; works when the phone is off; preferences checked in one place.
- **Cons:** the app usage reminder needs the user's current time zone on the server (sent by the app at each sync).

### Option 2 — Local notifications scheduled on each device

- **Pros:** works fully offline.
- **Cons:** duplicates across devices; stale when data changes elsewhere.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1. Push payloads never include amounts when hide amounts is on (NFR-PRIV-003); the email service
is chosen with hosting (ADR-0009).

## Consequences

- **Positive:** consistent notifications.
- **Negative / trade-offs:** reminders for changes still pending upload are computed after upload.
- **Follow-up work:** notification templates in both languages.

## Amendment accepted on 2026-12-08 (DEC-116)

- Besides visible notifications, the server sends FCM data messages without text to tell devices that
  something shared changed, collapsed per user; chat messages use high priority, everything else normal
  (ADR-0029, DEC-115). New types: joint account activity, friends and chat (BR-NOT-008).

## Amendment accepted on 2026-12-27 (DEC-266)

- A reminder that can be answered travels as a high-priority data message with its texts and its answers:
  only the app can add actions to a notification, so the app shows it. Every other notification is still
  shown by the system.

## Amendment proposed on 2026-12-30 (DEC-313)

- The phone also raises by itself the reminders and alerts it can know, with the same identity as the server's, so they
  come without a connection and are not repeated. Every visible push is a high-priority data message that the app shows
  (ADR-0044).
