# ADR-0028 — Real time for the chat: WebSocket and PostgreSQL LISTEN/NOTIFY

- **Status:** superseded on 2026-12-23: the app has no chat (DEC-217); the live connection is that of ADR-0039
- **Date:** 2026-12-08
- **Deciders:** product owner

## Context

The chat (FR-CHT-001 to FR-CHT-006, DEC-110) delivers messages at once to an open chat and by push
otherwise. The backend runs on Cloud Run with at most 2 instances (ADR-0009): two participants can be
connected to different instances.

## Decision drivers

- FR-CHT-006, BR-CHT-007, ADR-0009 (zero cost, 2 instances), ADR-0010 (Firebase tokens), ADR-0022.

## Options considered

### Option 1 — WebSocket only while a chat is open; fan-out through LISTEN/NOTIFY

- **Connection:** one socket serves every kind of chat: one-to-one, free group and membership
  (DEC-118). The app opens `wss://…/v1/chat/socket` when a chat is on screen and closes it when the
  user leaves the chat or the app goes to the background. The Firebase ID token travels in the
  handshake (`Sec-WebSocket-Protocol` subprotocol `bearer.<token>` or the `Authorization` header), never
  in the URL, so it does not reach logs. The server verifies it like any request and blocks
  unverified accounts (BR-AUT-006).
- **Sending:** messages are posted with `POST /v1/chat/messages` (idempotent by client id, so retrying after
  a lost answer is safe; nothing is queued offline, since sending needs a connection, DEC-128); the socket only delivers. The server stores the message with its own time
  and, after commit, issues `NOTIFY chat, '<conversation id>:<message id>'`. The payload carries only
  ids, never the text: PostgreSQL limits it to 8,000 bytes (DEC-118).
- **Fan-out:** each instance keeps one dedicated connection that runs `LISTEN chat`, through a direct
  connection or Supabase's session pooler (the transaction pooler does not support LISTEN). On a
  notification it reads the message from the database and writes it to the sockets it holds for participants of that
  conversation. Participants without an open socket get a push (ADR-0029).
- **Limits:** Cloud Run request timeout 3,600 s; the app reconnects with exponential backoff (1 s,
  doubling up to 60 s, with jitter) and downloads missed messages through the change feed on reconnect.
  Concurrency per instance raised so that open sockets do not exhaust it (target 250); maximum 2 instances.
- **Pros:** live delivery without polling; no extra service; works with 2 instances.
- **Cons:** an open socket keeps an instance billed while it is open (request-based billing); the
  free tier (ADR-0009) covers it only while open chats stay few; watched through ADR-0019's metrics.

### Option 2 — Firebase Cloud Messaging only

- **Cons:** delivery to an open chat depends on FCM latency and on data-message limits; typing feels slow.

### Option 3 — A managed real-time service

- **Cons:** new provider and cost outside the accepted stack.

## Decision

Option 1, accepted on 2026-12-08 as asked by the product owner (DEC-110), with the adjustments of DEC-117 to DEC-120 (DEC-116).

## Amendments

- 2026-12-09, product owner (DEC-155): new messages written without a connection wait on the device as
  pending and are posted when the connection returns, in order and each on its own; the client id keeps
  every retry from duplicating. Editing, deleting and changing chats still need a connection. The sending
  limit is 30 messages in any 60 seconds by the server's clock; beyond it the server answers with the
  seconds left and the device sends the message by itself then. Only chat messages use high-priority push.

- 2026-12-09, product owner (DEC-157): presence of the chat on screen lives in `chat_presence`, refreshed by
  the socket every 30 seconds and ignored after 60; each instance has an id stable across restarts
  (`yfa.chat.instance-id`, by default the host name) and deletes its own presence when it starts.

## Consequences

- **Positive:** chat in real time with the accepted stack.
- **Negative / trade-offs:** cost grows with time spent in open chats; one long-lived database
  connection per instance; ADR-0009 and ADR-0022 get the corresponding notes.
