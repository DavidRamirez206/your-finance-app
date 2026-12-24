# ADR-0039 — Change notices over a live socket while the app is open

- **Status:** accepted
- **Date:** 2026-12-14
- **Deciders:** product owner

## Context

ADR-0029 tells other users' devices to download through FCM data messages. While two friends use the app
at the same time, a friend request, an invitation, a split or a challenge reaches the other person only
when the data message arrives. A data message can take seconds or more, and devices without Google Play
services never get one. The product owner wants friends and shared things to update at once. The backend
now runs all the time on a host that keeps WebSockets open, and ADR-0028 already has one WebSocket
endpoint for chat.

## Decision drivers

- ADR-0028 (chat socket), ADR-0029 (change notices, no polling), FR-XCT-012, BR-NOT-008.
- Nothing new to install or pay for; no new library.
- One mechanism, not a second protocol.

## Options considered

### Option 1 — The chat socket stays open while the app is in the foreground and also carries change notices

The app opens the socket when it comes to the foreground and closes it when it goes to the background.
Showing a chat is a message on that socket, as before. After a change commits, the server sends
`{"type":"changes"}` to the open sockets of every affected user; the device then downloads, as it does
for a data message.

- **Pros:** reuses the endpoint, its sign-in and its reconnection; instant while the app is open.
- **Cons:** one open connection per device in the foreground; a socket held by another instance does not
  get the notice (the data message still arrives).

### Option 2 — Polling every few seconds

- **Cons:** forbidden by ADR-0029; cost and battery.

## Decision

Accepted on 2026-12-14: Option 1.

- The socket is `/v1/chat/socket`, signed in like any request. It is open while the app is in the
  foreground and closes as soon as the app goes to the background.
- The device sends `ping` every 30 seconds, so idle connections stay open.
- Every `ChangesForOthers` event and every direct change notice also go, after commit, to the open
  sockets of the affected users on the same instance, as `{"type":"changes"}`. The message carries no
  data; the device downloads through the change feed, so row level security still decides what it gets.
- The FCM data message is still sent (devices in the background, sockets on other instances).
- `show` and `hide` keep their meaning for the chat on screen (ADR-0028); `hide` no longer closes the
  socket.

## Consequences

- **Positive:** friends, invitations, splits and challenges appear on the other device at once.
- **Negative / trade-offs:** with several instances, only the instance holding the socket sends the
  live notice; the data message covers the rest.
- **Follow-up work:** none.

## Amendment

- **2026-12-23 (DEC-217):** with the chat withdrawn, the socket only carries change notices: `show`, `hide` and messages
  no longer exist. Its path stays `/v1/chat/socket` for the versions already installed.
