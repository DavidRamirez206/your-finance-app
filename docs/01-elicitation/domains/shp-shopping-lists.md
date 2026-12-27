# SHP — Shopping lists

> Requirements catalog for the shopping lists domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Shopping lists with priced items, and sharing them with other users. Shopping lists do not create
transactions.

## Functional requirements

### FR-SHP-001 — Create a shopping list

- **Statement:** The user can create a shopping list with a name, a description, a currency and items, each with a name, a price and a quantity, after confirming.
- **Source:** SRC L264
- **Status:** confirmed
- **Rules:** BR-SHP-001, BR-SHP-005, BR-XCT-010

### FR-SHP-002 — See shopping lists

- **Statement:** The user can see all shopping lists they own or belong to.
- **Source:** SRC L264
- **Status:** confirmed

### FR-SHP-003 — Edit a list and its items

- **Statement:** The user can edit a list's name, description and currency, and add, edit and remove items, within their role, after confirming.
- **Source:** SRC L264
- **Status:** confirmed
- **Rules:** BR-SHP-001, BR-SHP-002, BR-XCT-010

### FR-SHP-004 — Check off items

- **Statement:** The user can mark an item as bought or not bought.
- **Source:** DEC-040
- **Status:** confirmed
- **Rules:** BR-SHP-002

### FR-SHP-005 — List total

- **Statement:** The system shall show what the whole list costs and what the items still to buy cost.
- **Source:** SRC L264
- **Status:** assumed
- **Assumption:** The source gives each item a price but does not mention totals; showing them is a team proposal.

### FR-SHP-006 — Delete a list

- **Statement:** The owner can delete a list, after confirming.
- **Source:** DEC-040
- **Status:** confirmed
- **Rules:** BR-SHP-002, BR-SHP-003, BR-XCT-010

### FR-SHP-007 — Invite a member

- **Statement:** The owner can invite friends to a list, with the common invitation mechanism (FR-SHR-001).
- **Source:** SRC L264; DEC-027, DEC-040, DEC-107
- **Status:** confirmed
- **Rules:** BR-AUT-008, BR-SHP-002, BR-SHP-004

### FR-SHP-008 — Accept or decline an invitation

- **Statement:** The invited user can accept or decline the invitation; only after accepting do they see the list. A decline notifies nobody (DEC-136).
- **Source:** DEC-040, DEC-136
- **Status:** confirmed
- **Rules:** BR-SHP-004, BR-SHR-008

### FR-SHP-009 — Leave a list or revoke access

- **Statement:** A member or the owner can leave a list, and the owner can revoke a member's access, after confirming. When the owner leaves, the common succession applies (BR-SHR-004, DEC-136).
- **Source:** DEC-040, DEC-136
- **Status:** confirmed
- **Rules:** BR-SHP-002, BR-SHP-004, BR-SHR-004, BR-XCT-010

### FR-SHP-010 — Record the purchase of a list

- **Statement:** The owner or a member of a list can record as an expense of theirs the total of the items bought and not recorded yet, starting from a new expense with that amount, the list's currency and its name as the note.
- **Source:** DEC-244
- **Status:** assumed
- **Assumption:** Whoever paid records it.
- **Rules:** BR-SHP-002, BR-SHP-005, BR-SHP-007, BR-SHP-008, BR-TRX-001, BR-XCT-010
- **Depends on:** FR-SHP-004, FR-TRX-002

## Business rules

### BR-SHP-001 — Field limits

- **Rule:** List name 1–30 characters (required); description up to 500 characters (optional); currency required; item name 1–50 characters (required).
- **On violation:** The list or item is not saved.
- **Source:** SRC L264; DEC-023
- **Status:** assumed
- **Assumption:** Lengths and optional fields are team proposals.
- **Applies to:** FR-SHP-001, FR-SHP-003

### BR-SHP-002 — Roles and permissions

- **Rule:** The owner edits the list, manages members and can delete it. Members add, edit, check off and remove items, and can leave. Only the owner changes the list's name, description and currency.
- **On violation:** The action is not offered.
- **Source:** DEC-040
- **Status:** confirmed
- **Applies to:** FR-SHP-003, FR-SHP-004, FR-SHP-006, FR-SHP-007, FR-SHP-009

### BR-SHP-003 — Deleting a shared list

- **Rule:** Deleting a list removes it for every member.
- **On violation:** —
- **Source:** DEC-040
- **Status:** confirmed
- **Applies to:** FR-SHP-006

### BR-SHP-004 — Sharing notifications

- **Rule:** Invitations, acceptances, departures, revocations, deletion of the list and changes to items notify the other people on the list (sharing notification type).
- **On violation:** —
- **Source:** DEC-040
- **Status:** confirmed
- **Applies to:** FR-SHP-007, FR-SHP-008, FR-SHP-009

### BR-SHP-005 — Item prices

- **Rule:** Prices are in the list's currency, from 0 to 999,999,999.99 with two decimals; a price is required (0 allowed). Changing the list's currency does not convert prices.
- **On violation:** The price is rejected.
- **Source:** SRC L264; DEC-007
- **Status:** assumed
- **Assumption:** Allowing 0 and not converting on currency change are team proposals.
- **Applies to:** FR-SHP-001, FR-SHP-003

### BR-SHP-006 — At most 50 items per list

- **Rule:** A list holds at most 50 items, bought or not. Adding the 51st item is refused; removing an item frees a place.
- **On violation:** The item is not added and the user is told the list is full.
- **Source:** DEC-198
- **Status:** confirmed
- **Applies to:** FR-SHP-001, FR-SHP-003

### BR-SHP-007 — Quantity of an item

- **Rule:** An item has a quantity, a whole number from 1 to 999, 1 by default. Its price is of one unit: the item costs its price by its quantity, in the totals of the list and in what each member contributed.
- **On violation:** The item is not saved.
- **Source:** DEC-267
- **Status:** assumed
- **Assumption:** The product owner asked for the quantity; whole units and the limit are team proposals.
- **Applies to:** FR-SHP-001, FR-SHP-003, FR-SHP-005, FR-SHP-010

### BR-SHP-008 — Purchases already recorded

- **Rule:** When a member records the purchase of a list, the items that made it up are marked as recorded for everyone on the list, and the next purchase counts only the bought items without the mark. Taking the expense back right after recording it removes the mark, and so does marking the item as not bought. Deleting the expense later does not.
- **On violation:** When the list cannot be marked, as a shared one without a connection, the expense stays recorded and the user is told.
- **Source:** DEC-267
- **Status:** confirmed
- **Applies to:** FR-SHP-004, FR-SHP-010

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-AUT-008 | Authentication | Usernames only link users. |
| FR-NOT-003 | Notifications | Sharing notifications. |
