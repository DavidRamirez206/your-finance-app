# ADR-0004 — Time handling

- **Status:** accepted
- **Date:** 2026-12-07
- **Deciders:** product owner

## Context

The user never chooses a transaction date (DEC-010). Offline transactions keep the moment they were
recorded, using the device clock corrected by the offset to the server clock measured at the last
contact, and the server also stores its receipt time; implausible times make the upload fail (DEC-059).
Periods (days, weeks, months from the month start day, years) use the device time zone.

## Decision drivers

- BR-TRX-007, BR-XCT-007, BR-XCT-013, BR-SET-004.
- BR-TRX-009 — the per-account order depends on these times.

## Options considered

### Option 1 — Corrected device time + server receipt time

- Every API response carries the server time; the app keeps `offset = serverTime − deviceTime` (median of the last 5 measurements).
- `recordedAt = deviceNow + offset`, stored as a UTC instant, with the IANA time zone of the device at that moment.
- The server stores `receivedAt` and rejects a command whose `recordedAt` is later than `receivedAt` + 2 minutes, or earlier than the latest stored transaction of any account it affects.

- **Pros:** keeps real recording times offline; detects clock tampering; deterministic ordering.
- **Cons:** an offline device whose clock is changed after the last contact can still shift times within plausible bounds.

### Option 2 — Server receipt time only

- **Pros:** fully trustworthy.
- **Cons:** an expense recorded on Friday and uploaded on Monday appears on Monday; breaks period statistics. Rejected by DEC-059.

## Decision

Accepted on 2026-12-07: the recommendation below.

## Recommendation

Option 1, plus:

- Period boundaries are computed on the device with the current device time zone (BR-XCT-013), using a date-time library with IANA zones (`java.time` on both sides).
- The stored zone of each transaction is informational (shown in details) and never changes its period.
- Ties in `recordedAt` are broken by a per-account sequence assigned by the server on acceptance.

## Consequences

- **Positive:** order and statistics are stable across devices.
- **Negative / trade-offs:** a rare legitimate rejection (device clock badly off and never synced) goes to failed-upload handling.
- **Follow-up work:** tests for clock skew, zone changes and daylight saving transitions.
