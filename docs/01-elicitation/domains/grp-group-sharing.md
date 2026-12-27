# GRP — Group sharing

> Requirements catalog for the group sharing domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

Sharing finances with a partner, family or friends to make better decisions together (SRC L266). The
client stated the goal and that groups are formed by username, but not how the feature should work.
The team proposal below was accepted in DEC-057, for a release after the core app. It is designed
around three ideas: see
shared money together, plan spending together, and settle shared expenses without awkward
conversations.

## Functional requirements

> Release: after the core app (DEC-057). Specify and build after the other domains.

### FR-GRP-001 — Create a group

- **Statement:** The user can create a group with a name and a color, becoming its owner, after confirming.
- **Source:** SRC L266; DEC-016, DEC-057
- **Status:** confirmed
- **Rules:** BR-GRP-001, BR-GRP-004, BR-XCT-010

### FR-GRP-002 — Invite members

- **Statement:** The owner can invite friends; each invitee accepts or declines (FR-SHR-001, FR-SHR-002).
- **Source:** SRC L266; DEC-016, DEC-057, DEC-027, DEC-107
- **Status:** confirmed
- **Rules:** BR-AUT-008, BR-GRP-001, BR-GRP-004

### FR-GRP-003 — Leave a group or remove members

- **Statement:** A member can leave a group and the owner can remove members or delete the group, after confirming.
- **Source:** DEC-016, DEC-057
- **Status:** confirmed
- **Rules:** BR-GRP-001, BR-GRP-005, BR-XCT-010

### FR-GRP-004 — Share accounts with a group

- **Statement:** A member can share selected accounts of their own with a group, never a joint account (BR-ACC-018); the other members can see those accounts' balances and transactions but never change them.
- **Source:** SRC L266; DEC-016, DEC-057
- **Status:** confirmed
- **Rules:** BR-GRP-002, BR-GRP-005

### FR-GRP-005 — Group budget

- **Statement:** Members can create a budget for the group; it counts the expenses that members attach to the group, from any of their accounts, and notifies every member with the usual budget alerts.
- **Source:** SRC L266; DEC-016, DEC-057
- **Status:** confirmed
- **Rules:** BR-GRP-002

### FR-GRP-006 — Split a shared expense

- **Statement:** A member who records an expense can split it among group members, or among 1 to 9 friends without a group (DEC-209), equally, by amounts or by percentages; when the others accept their share, the system creates the corresponding debts (lent for the payer, borrowed for each of them), which are then repaid as ordinary debts. Accepting, each of them says what category their share is an expense of.
- **Source:** SRC L266; DEC-016, DEC-057, DEC-209, DEC-250
- **Status:** confirmed
- **Rules:** BR-GRP-003, BR-GRP-006
- **Depends on:** FR-DBT-001, FR-DBT-002

### FR-GRP-007 — Group activity

- **Statement:** Members can see a feed of the group's activity: new shared transactions, budget alerts, split requests and repayments.
- **Source:** DEC-016, DEC-057
- **Status:** confirmed
- **Rules:** BR-GRP-002

### FR-GRP-008 — Split with people without the app

- **Statement:** The user can include in a split saved people who do not use the app, whose part becomes at once a debt they have with the user, and can stop expecting that part while nothing of it was paid.
- **Source:** DEC-251
- **Status:** confirmed
- **Rules:** BR-GRP-003, BR-GRP-006, BR-DBT-007
- **Depends on:** FR-GRP-006, FR-DBT-001

## Business rules

### BR-GRP-001 — Roles

- **Rule:** A group has one owner and members. The owner invites, removes and deletes, and creates, changes and deletes the group's budgets (DEC-139); every member shares their own data, sees the budgets and can leave. If the owner leaves, ownership passes to the longest-standing member.
- **On violation:** The action is not offered.
- **Source:** DEC-016, DEC-057
- **Status:** confirmed
- **Applies to:** FR-GRP-001, FR-GRP-002, FR-GRP-003

### BR-GRP-002 — Nothing is shared without explicit choice

- **Rule:** Only what a member explicitly shares (accounts, expenses attached to the group, splits) is visible to the group. Other members never see anything else of the user's finances. Hide amounts applies to what each viewer sees.
- **On violation:** —
- **Source:** DEC-016, DEC-057, DEC-027
- **Status:** confirmed
- **Applies to:** FR-GRP-004, FR-GRP-005, FR-GRP-007

### BR-GRP-003 — Splits

- **Rule:** The shares of a split add up exactly to the expense amount. A split is among members of one group, or among the payer and 1 to 9 of their friends without a group (DEC-209). A member can decline their share. Debts are created only for accepted shares, in the expense's currency. Accepting, the member chooses their account and the due date; the payer can cancel a split while no other member has accepted (DEC-138). The two debts of an accepted share are one linked debt (DEC-219). People without the app count among the 9 and accept nothing (DEC-251). A movement of a debt, or an expense paid from a joint account of another person, is not split.
- **On violation:** The split is not saved.
- **Source:** DEC-016, DEC-057, DEC-138, DEC-209, DEC-219, DEC-251
- **Status:** confirmed
- **Applies to:** FR-GRP-006

### BR-GRP-004 — Group size

- **Rule:** A group has 2 to 10 members including the owner; a user can belong to up to 5 groups.
- **On violation:** Further invitations are refused.
- **Source:** DEC-016, DEC-057
- **Status:** confirmed
- **Applies to:** FR-GRP-001, FR-GRP-002

### BR-GRP-005 — Leaving stops sharing

- **Rule:** When a member leaves or is removed, their shared accounts stop being visible to the group, and they lose access to the group's data. Debts already created by splits remain. The expenses they attached stay in the group's history and budgets; their shares still waiting for an answer are cancelled and the payer is told (DEC-139).
- **On violation:** —
- **Source:** DEC-016, DEC-057, DEC-139
- **Status:** confirmed
- **Applies to:** FR-GRP-003, FR-GRP-004

### BR-GRP-006 — Each person spends their part

- **Rule:** In statistics and personal budgets, an expense counts for whoever paid it less the parts others owe of it, and never below 0; each accepted part counts for whoever owes it as an expense, on the date of the expense, in the category they chose and, in the cash flow, as bought with credit. In the detailed cash flow the parts others owe were lent. Repayments never count. The parts owed and those still waiting for an answer fit in the expense: it is not lowered below them and does not change its currency or type; it is not deleted while a part is owed. An accepted adjustment of the debt changes the part of both people. A part is given up only without repayments and when nobody accepted it in the app. Group budgets count the whole expense.
- **On violation:** The change is refused.
- **Source:** DEC-250, DEC-251
- **Status:** confirmed
- **Applies to:** FR-GRP-006, FR-GRP-008

## NFR candidates

| Source | Statement (English) | Likely category |
|---|---|---|
| DEC-016 | Shared data is visible only to current group members; access is revoked immediately on leaving. | privacy, security |

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-AUT-008 | Authentication | Usernames only link users. |
| FR-DBT-001 | Debts | Splits create debts. |
| FR-DBT-002 | Debts | Splits create debts. |
