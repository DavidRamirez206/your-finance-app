# GRP — Group sharing: specification

> Detailed specification of the group sharing domain.
> Requirements: `../01-elicitation/domains/grp-group-sharing.md`.
> Release: after the core app (DEC-057).

## 1. Overview

Groups let a partner, family or friends see chosen money together, plan spending together and settle
shared expenses. Nothing is shared unless a member explicitly chooses it. Splits create ordinary debts.

Depends on: AUT (usernames), ACC, TRX, BUD, DBT, NOT.

## 2. Entities

### Group

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| name | Name | text | yes | 1–30 | — | owner |
| color | Color | text | yes | `#RRGGBB` | — | owner |
| owner | Owner | reference | yes | one | creator | system |
| members | Members | references | yes | 2–10 including owner once full (BR-GRP-004) | owner | system |

### Shared account

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| group | Group | reference | yes | — | — | member |
| account | Account shared | reference | yes | owned by the sharing member | — | member |

### Split

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| expense | Expense being split | reference | yes | recorded by the payer | — | member |
| mode | equal, amounts, percentages | enum | yes | — | equal | member |
| shares | Member and amount | list | yes | Σ = expense amount (BR-GRP-003) | — | member |
| state per share | pending, accepted, declined, cancelled | enum | yes | — | pending | member |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Pending: split proposed
    Pending --> Accepted: member accepts (debts created)
    Pending --> Declined: member declines
    Pending --> Cancelled: member leaves or is removed (DEC-139)
```

## 4. Domain invariants

- BR-GRP-002 — Only explicitly shared items are visible to the group.
- BR-GRP-003 — Shares add up exactly to the expense.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| GroupInvitation, MemberJoined, MemberLeft, SplitProposed, SplitAnswered, GroupBudgetAlert | group actions | NOT (sharing type; budget alerts as budgets type) |

## 6. Permissions

Owner: invite, remove members, delete the group, create, change and delete group budgets (DEC-139).
Member: share own accounts, attach own expenses, propose and answer splits, see the budgets, leave.
Shared data is read-only for others.

## 7. Functional requirements

### FR-GRP-001 — Create a group

**Description:** Name and color; the creator is the owner.

**Actor:** user · **Trigger:** creating a group

**Preconditions**
- Connectivity; the user belongs to fewer than 5 groups (BR-GRP-004).

**Main flow**
1. The user enters name and color; the system asks to confirm (BR-XCT-010) and creates the group with the user as owner (BR-GRP-001).

**Alternative and error flows**
- **A1 — Five groups already** (BR-GRP-004): refused.

**Postconditions**
- The group has one member.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30 | — | BR-GRP-001 |
| color | text | yes | `#RRGGBB` | — | — |

**Acceptance criteria**

- **AC-GRP-001-01 — Owner (BR-GRP-001)**
  Given Ana in no group
  When she creates "Home" and confirms
  Then "Home" exists with Ana as owner and only member
- **AC-GRP-001-02 — Group limit (BR-GRP-004)**
  Given Ana in 5 groups
  When she creates another
  Then it is refused
- **AC-GRP-001-03 — Confirmation (BR-XCT-010)**
  Given a group filled in
  When Ana declines
  Then nothing is created

**Edge cases**
- None.

**Traceability:** FR-GRP-001 · BR-GRP-001, BR-GRP-004, BR-XCT-010 · DEC-016, DEC-057 · SRC L266

### FR-GRP-002 — Invite members

**Description:** Exact username; invitee accepts or declines.

**Actor:** owner · **Trigger:** inviting

**Preconditions**
- Connectivity; fewer than 10 members (BR-GRP-004).

**Main flow**
1. The owner chooses friends (BR-SHR-003); each invitee is notified.
2. On acceptance the invitee becomes a member (BR-GRP-001).

**Alternative and error flows**
- **A1 — Group full or invitee in 5 groups** (BR-GRP-004): refused.

**Postconditions**
- New members see only what others share (BR-GRP-002).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| friends | users | yes | current friends | — | BR-SHR-003, BR-GRP-004 |

**Acceptance criteria**

- **AC-GRP-002-01 — Join (BR-GRP-001)**
  Given Ana owner of "Home"
  When she invites "luis.g" and Luis accepts
  Then Luis is a member of "Home"
- **AC-GRP-002-02 — Full group (BR-GRP-004)**
  Given "Home" with 10 members
  When Ana invites another user
  Then it is refused
- **Withdrawn: AC-GRP-002-03 — No suggestions** (DEC-108: the owner chooses among friends).
- **AC-GRP-002-04 — Only friends (BR-SHR-003)**
  Given Ana is friends with Luis and not with Marta
  When she invites people to "Home"
  Then Luis is offered and Marta is not

**Edge cases**
- Only the owner invites.

**Traceability:** FR-GRP-002 · BR-AUT-008, BR-GRP-001, BR-GRP-004, BR-SHR-003 · DEC-027, DEC-057, DEC-107 · SRC L266

### FR-GRP-003 — Leave a group or remove members

**Description:** Members leave; the owner removes members or deletes the group.

**Actor:** member, owner · **Trigger:** leaving, removing, deleting

**Preconditions**
- Connectivity.

**Main flow**
1. The system asks to confirm (BR-XCT-010).
2. The member loses access and their shared accounts stop being visible (BR-GRP-005). If the owner leaves, ownership passes to the longest-standing member (BR-GRP-001).

**Alternative and error flows**
- None.

**Postconditions**
- Debts created by accepted splits remain (BR-GRP-005). The expenses the person attached stay in the group's history and budgets; their shares still waiting for an answer are cancelled and the payer is told (DEC-139).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| member | reference | yes | — | — | BR-GRP-001, BR-GRP-005 |

**Acceptance criteria**

- **AC-GRP-003-01 — Leaving hides shared accounts (BR-GRP-005)**
  Given Luis shared "Luis wallet" with "Home"
  When Luis leaves and confirms
  Then the other members no longer see "Luis wallet"
- **AC-GRP-003-02 — Owner leaves (BR-GRP-001)**
  Given Ana owner, Luis joined first and Marta later
  When Ana leaves
  Then Luis becomes the owner
- **AC-GRP-003-03 — Debts remain (BR-GRP-005)**
  Given an accepted split where Luis owes Ana 50,000.00
  When Luis leaves
  Then the debt still exists for both
- **AC-GRP-003-04 — Confirmation (BR-XCT-010)**
  Given Luis asks to leave
  When he declines
  Then he stays
- **Withdrawn: AC-GRP-003-05 — Leaving detaches and declines** (DEC-139 replaces it with AC-GRP-003-06 and AC-GRP-003-07).
- **AC-GRP-003-06 — Attached expenses stay (BR-GRP-005)**
  Given Marta's expense of 100.00 attached to "Home", counted in its budget "Food"
  When Marta leaves
  Then the expense is still attached, the members still see it and "Food" still counts it in the period of the expense's date, the period in course included; Marta can attach nothing more to "Home"
- **AC-GRP-003-07 — Pending shares are cancelled (BR-GRP-005)**
  Given Ana's split with Luis and Marta, both pending
  When Marta leaves, and later Ana removes Luis
  Then each of their shares is cancelled, no debt is created and Ana is told each time

**Edge cases**
- The last member leaving deletes the group.

**Traceability:** FR-GRP-003 · BR-GRP-001, BR-GRP-005, BR-XCT-010 · DEC-057, DEC-138, DEC-139

### FR-GRP-004 — Share accounts with a group

**Description:** A member shares own accounts read-only.

**Actor:** member · **Trigger:** sharing an account

**Preconditions**
- Membership.

**Main flow**
1. The member chooses own accounts to share (BR-GRP-002).
2. Other members see their balances and transactions, read-only, masked by each viewer's hide amounts; sharing can be stopped at any time (BR-GRP-005).

**Alternative and error flows**
- None.

**Postconditions**
- Nothing else of the member is visible.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| accounts | references | yes | own accounts | — | BR-GRP-002 |

**Acceptance criteria**

- **AC-GRP-004-01 — Only what is shared (BR-GRP-002)**
  Given Ana shares "Joint checking" with "Home" and not "Savings"
  When Luis views "Home"
  Then he sees "Joint checking" with its transactions and not "Savings"
- **AC-GRP-004-02 — Read-only (BR-GRP-002)**
  Given Luis viewing "Joint checking"
  When he looks for edit or delete actions
  Then none is offered
- **AC-GRP-004-03 — Stop sharing (BR-GRP-005)**
  Given "Joint checking" shared
  When Ana stops sharing it
  Then Luis no longer sees it

**Edge cases**
- Shared accounts do not count in other members' statistics.

**Traceability:** FR-GRP-004 · BR-GRP-002, BR-GRP-005 · DEC-057 · SRC L266

### FR-GRP-005 — Group budget

**Description:** A budget counting expenses members attach to the group.

**Actor:** owner, members · **Trigger:** creating a group budget

**Preconditions**
- Membership.

**Main flow**
1. The owner creates a budget as in FR-BUD-001, owned by the group; only the owner changes or deletes it, and every member sees it (DEC-139).
2. Members attach their own expenses to the group, or detach them, at any time, older ones included; an expense is attached to one group at most; only attached expenses count (BR-GRP-002); alerts go to every member.
3. The budget's periods use the month start day and time zone of the owner who created it, fixed at creation (DEC-138).

**Alternative and error flows**
- None.

**Postconditions**
- Each member sees attached expenses only as amount, category and who attached them.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| budget | as FR-BUD-001 | yes | — | — | BR-GRP-002 |

**Acceptance criteria**

- **AC-GRP-005-01 — Attached expenses count (BR-GRP-002)**
  Given a "Home" budget of 2,000,000.00 monthly
  When Ana attaches a 300,000.00 grocery expense and Luis attaches 200,000.00
  Then the budget shows 500,000.00 spent
- **AC-GRP-005-02 — Unattached do not (BR-GRP-002)**
  Given Ana's other expenses not attached
  When the budget is computed
  Then they do not count and Luis cannot see them
- **AC-GRP-005-03 — Only the owner manages the budgets (BR-GRP-001)**
  Given "Home" owned by Ana with Luis as a member
  When Luis tries to create, change or delete a budget of "Home"
  Then it is refused; Ana's budget "Food" is seen by Luis

**Edge cases**
- An attached expense later deleted stops counting.

**Traceability:** FR-GRP-005 · BR-GRP-001, BR-GRP-002 · DEC-057, DEC-138, DEC-139

### FR-GRP-006 — Split a shared expense

**Description:** The payer splits an expense; accepted shares become debts.

**Actor:** member (payer), other members · **Trigger:** splitting an expense

**Preconditions**
- The payer recorded the expense.

**Main flow**
1. The payer chooses members and the mode (equal, amounts, percentages); the system checks the shares add up (BR-GRP-003).
2. Each member accepts or declines their share.
3. Accepting, the member chooses one of their accounts and the due date. For each accepted share the system creates a borrowed debt for the member with that account and date, and a lent debt for the payer with the expense's account and the same date, in the expense's currency, with no account movement at creation. Each debt's counterparty is the other person, linked to them; the currency is added to the member's currencies when missing (DEC-138).
4. While no other member has accepted, the payer can cancel the split; those still asked are told (DEC-138).

**Alternative and error flows**
- **A1 — Shares do not add up** (BR-GRP-003): rejected.
- **A2 — Cancel after an acceptance** (DEC-138): refused; accepted shares are handled as debts.

**Postconditions**
- Repayments follow the debts rules.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| shares | list | yes | Σ = amount, each > 0 | equal | BR-GRP-003 |

**Acceptance criteria**

- **AC-GRP-006-01 — Equal split (BR-GRP-003)**
  Given Ana paid 150,000.00 for dinner
  When she splits it equally with Luis and Marta and both accept
  Then Ana has lent debts of 50,000.00 to each, and each has a borrowed debt of 50,000.00 to Ana
- **AC-GRP-006-02 — Rounding (BR-GRP-003)**
  Given 100,000.00 split equally in 3
  When the shares are computed
  Then they are 33,333.34 for the payer and 33,333.33 for each of the others
- **AC-GRP-006-03 — Must add up (BR-GRP-003)**
  Given amounts 60,000.00 and 50,000.00 for a 100,000.00 expense
  When the split is saved
  Then it is rejected
- **AC-GRP-006-04 — Declined share (BR-GRP-003)**
  Given Marta declines her share
  When the split settles
  Then no debt involves Marta
- **AC-GRP-006-05 — Account and due date chosen on accepting (DEC-138)**
  Given Luis's share of 50,000.00 of Ana's dinner, paid from "Checking"
  When Luis accepts it into "Bank" with due date 30 April
  Then Luis has a borrowed debt in "Bank" due 30 April with Ana as counterparty, and Ana a lent debt in "Checking" due 30 April with Luis as counterparty, both linked to the other user
- **AC-GRP-006-06 — Currency added (DEC-138)**
  Given an expense of 100.00 EUR split with Luis, who does not have EUR
  When Luis accepts his share
  Then EUR is among his currencies and his debt is in EUR
- **AC-GRP-006-07 — Cancel while nobody accepted (DEC-138)**
  Given Ana's split with Luis and Marta, both pending
  When Ana cancels it
  Then the split no longer exists and both are told; once Luis has accepted a split, cancelling it is refused
- **AC-GRP-006-11 — The repayment of a share waits for the payer (DEC-219)**
  Given Luis accepted his share of Ana's expense
  When Luis repays 10,000.00
  Then the repayment counts for both and waits for Ana, who confirms or rejects it
- **AC-GRP-006-12 — Each one their part (BR-GRP-006)**
  Given Ana's dinner of 150,000.00 on 8 March, with 50,000.00 asked of Luis
  When Luis accepts it in "Groceries"
  Then the dinner counts 100,000.00 in Ana's statistics and budgets, Luis has an expense of 50,000.00 in "Groceries" on 8 March, no account changes, and repaying it is not another expense
- **AC-GRP-006-13 — The parts fit in the expense (BR-GRP-006)**
  Given that dinner with the 50,000.00 of Luis, asked or accepted
  When Ana lowers it to 49,999.99, turns it into an income or, once accepted, deletes it
  Then it is refused; lowering it to 50,000.00 is accepted and she spent nothing
- **AC-GRP-006-14 — An adjustment (BR-GRP-006, DEC-142)**
  Given the accepted part of 50,000.00
  When both agree that it is 10,000.00 less, and Luis repays the 40,000.00
  Then the part of both is 40,000.00 before and after the repayment
- **AC-GRP-006-15 — It no longer fits (BR-GRP-006)**
  Given a part asked of Luis that no longer fits in the expense
  When he accepts it
  Then it is refused and he is told that the expense changed
- **AC-GRP-006-16 — Detailed cash flow (BR-GRP-006)**
  Given Ana's dinner of 150,000.00 of which Marta owes 50,000.00
  When the detailed cash flow is shown
  Then 100,000.00 are expenses and 50,000.00 were lent, and the start plus every line is the end

**Edge cases**
- The payer's own share creates no debt.

**Assumptions**
- Debts from splits move no money at creation (the expense already did); team proposal within the accepted design.

**Traceability:** FR-GRP-006 · BR-GRP-003, BR-GRP-006 · DEC-057, DEC-138, DEC-250 · SRC L266

### FR-GRP-008 — Split with people without the app

**Description:** Someone who does not use the app takes part in a split.

**Actor:** user · **Trigger:** splitting an expense

**Preconditions**
- The user recorded the expense from an account of their own.

**Main flow**
1. The user chooses saved people, or creates one, together with friends or without them, the mode, and the day they pay by.
2. The system works out everyone's part together (BR-GRP-003). The friends are asked for theirs as in FR-GRP-006, with the parts of the people without the app inside the payer's.
3. Each person without the app gets a lent debt with the user, with the expense's account and currency and that due date. No account changes.

**Alternative and error flows**
- **A1 — The friends cannot be asked:** nothing is created.
- **A2 — The user stops expecting a part** (BR-GRP-006): the debt is deleted and the expense counts whole again.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| people | list of counterparties | yes | 1–9 with the friends | — | BR-GRP-003 |
| due date | date | yes | today or later | in 30 days | BR-DBT-005 |

**Acceptance criteria**

- **AC-GRP-008-01 — A debt at once (BR-GRP-006)**
  Given Ana's dinner of 150,000.00 from "Wallet", without a connection
  When she splits it in equal parts with Marta, who has no app
  Then Marta owes her 75,000.00, "Wallet" does not change, and Ana spent 75,000.00
- **AC-GRP-008-02 — Stop expecting it (BR-GRP-006)**
  Given Marta's part
  When Ana stops expecting it
  Then the debt is gone and Ana spent 150,000.00; with a repayment, or when a friend accepted the part in the app, it is refused
- **AC-GRP-008-03 — Checks (BR-GRP-003, BR-DBT-005)**
  Given Ana's dinner
  When the parts do not add up, there are more than 9 people, a person does not exist, the date is missing or past, or the account belongs to another person
  Then the split is refused and nothing is created
- **AC-GRP-008-04 — With friends too (BR-GRP-003)**
  Given Ana's dinner of 150,000.00
  When she splits it in equal parts with Luis, a friend, and Marta, who has no app
  Then Luis is asked for 50,000.00 and sees 100,000.00 for Ana, and Marta owes 50,000.00; without a connection nothing is created

**Traceability:** FR-GRP-008 · BR-GRP-003, BR-GRP-006 · DEC-251

### FR-GRP-007 — Group activity

**Description:** A feed of shared activity.

**Actor:** member · **Trigger:** opening the group

**Preconditions**
- Membership.

**Main flow**
1. The system lists, newest first: new transactions in shared accounts, budget alerts, split proposals and answers, repayments of split debts, joins and departures — only items shared with the group (BR-GRP-002). A cancelled split leaves the activity (DEC-138).

**Alternative and error flows**
- None.

**Postconditions**
- None.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-GRP-002 |

**Acceptance criteria**

- **AC-GRP-007-01 — Shared only (BR-GRP-002)**
  Given Ana records an expense in shared "Joint checking" and another in unshared "Savings"
  When Luis opens the feed
  Then only the "Joint checking" expense appears

**Edge cases**
- Hide amounts masks feed amounts for the viewer.

**Traceability:** FR-GRP-007 · BR-GRP-002 · DEC-057

### FR-GRP-006 (DEC-209) — Split with friends outside a group

**Acceptance criteria**

- **AC-GRP-006-08 — Friends without a group (BR-GRP-003)**
  Given Ana recorded a dinner of 100,000.00 and is friends with Luis and Marta, with no group in common
  When she splits it equally with both
  Then Luis and Marta are asked for 33,333.00 each and Ana's share is 33,334.00
- **AC-GRP-006-09 — Only friends (BR-SHR-003)**
  Given Ana and Pedro are not friends
  When Ana splits an expense with Pedro without a group
  Then the split is refused and nothing is saved
- **AC-GRP-006-10 — Accepted share (BR-GRP-003)**
  Given Luis was asked for 33,333.00 by Ana
  When he accepts it into "Cash" due on 2027-01-15
  Then Luis owes Ana 33,333.00, Ana is owed 33,333.00 by Luis, and no account balance changes

**Traceability:** FR-GRP-006 · BR-GRP-003 · DEC-209
