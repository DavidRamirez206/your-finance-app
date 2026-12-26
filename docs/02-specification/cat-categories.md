# CAT — Categories & subcategories: specification

> Detailed specification of the categories and subcategories domain.
> Requirements: `../01-elicitation/domains/cat-categories.md`.

## 1. Overview

Categories classify income and expenses in two levels. Each user starts with the default catalog
(listed in the requirements catalog) and can create, edit, hide and delete their own categories and
subcategories. Each category has a type (income or expense) and every category and subcategory has a
nature (none, must, need, want) used by spending statistics.

Used by: TRX, PLN, BUD, STA, HOM.

## 2. Entities

### Category

| Attribute | Meaning | Type | Required | Constraints | Default | Set by |
|---|---|---|---|---|---|---|
| id | Identifier | reference | yes | unique | — | system |
| owner | User | reference | yes | — | — | system |
| parent | Parent category; empty for a category | reference | no | parent must have no parent (BR-CAT-002) | empty | user |
| type | income or expense | enum | yes | a subcategory takes its parent's type | — | user / system |
| serves for both | it serves for income and expenses at once; type is then the one it was created for | boolean | yes | BR-CAT-011; never on a default entry; a subcategory takes its parent's | false | user / system |
| name | Name | text | custom entries | 1–30 characters; unique among siblings that serve for the same type ignoring case and accents (BR-CAT-003); a default entry has no stored name: it comes from the catalog in the user's language (BR-CAT-007) | — | user |
| defaultKey | Identifier of a default entry | text | no | set only for default categories | — | system |
| nature | none, must, need, want | enum | yes | BR-CAT-001 | none (custom) or catalog value | user |
| icon | Icon identifier | text | yes | from the app's icon set | catalog icon | user |
| visible | Shown for new records | boolean | yes | BR-CAT-006 | true | user |

## 3. States

```mermaid
stateDiagram-v2
    [*] --> Visible: created
    Visible --> Hidden: user hides it (or its parent)
    Hidden --> Visible: user shows it
    Visible --> [*]: deleted while unreferenced
    Hidden --> [*]: deleted while unreferenced
```

| From | To | Trigger | Guard | Effects |
|---|---|---|---|---|
| Visible | Hidden | hide | — | not offered for new records; subcategories hidden too |
| Hidden | Visible | show | parent visible | offered again |
| any | deleted | delete | BR-CAT-004 | removed |

## 4. Domain invariants

- BR-CAT-002 — At most two levels.
- BR-CAT-003 — Sibling names are unique per type.
- BR-CAT-004 — Referenced categories cannot be deleted.
- BR-CAT-008 — A record's category type matches the record type.

## 5. Events and notifications

| Event | When | Consumed by |
|---|---|---|
| CategoryChanged | nature or name changed | STA (nature statistics), BUD |

## 6. Permissions

Each user's categories are private.

## 7. Functional requirements

### FR-CAT-001 — Default catalog

**Description:** Every new user receives the default catalog with types, natures and icons.

**Actor:** system · **Trigger:** registration

**Preconditions**
- None.

**Main flow**
1. The system creates every default category and subcategory of the catalog for the user, with its type, nature (BR-CAT-001) and icon.
2. Names of default entries are always shown in the user's language (BR-CAT-007).

**Alternative and error flows**
- None.

**Postconditions**
- The user has 10 expense categories and 1 income category with their subcategories.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| — | — | — | — | — | BR-CAT-001, BR-CAT-007 |

**Acceptance criteria**

- **AC-CAT-001-01 — Catalog with natures (BR-CAT-001)**
  Given a newly registered user
  When they look at their categories
  Then "Food & drinks" has nature need, and its subcategory "Bar, café" has nature want
- **AC-CAT-001-02 — Names follow the language (BR-CAT-007)**
  Given a new user with language Spanish
  When they look at their categories
  Then "Food & drinks" is shown as "Comida y bebidas", and switching to English shows "Food & drinks"
- **AC-CAT-001-03 — Own names stay as written (BR-CAT-007)**
  Given the user created the category "Mercado" with language Spanish
  When they switch to English
  Then it is still "Mercado", and the default "Comestibles" is shown as "Groceries"
- **AC-CAT-001-04 — No junk entries**
  Given a newly registered user
  When they look at the subcategories of "Food & drinks"
  Then there are exactly three: "Bar, café", "Groceries" and "Restaurant, fast food"

**Edge cases**
- "Delete all data" restores the default catalog (BR-SET-007).

**Assumptions**
- Natures beyond those given by the client, and icons, are team proposals (the catalog lists them).

**Traceability:** FR-CAT-001 · BR-CAT-001, BR-CAT-007 · DEC-015 · SRC L279-419

### FR-CAT-002 — Create a category

**Description:** The user creates a top-level category.

**Actor:** user · **Trigger:** creating a category

**Preconditions**
- None.

**Main flow**
1. The user enters name, what it serves for (income, expense or both), nature (default none) and icon.
2. The system validates (BR-CAT-003, BR-CAT-001), asks to confirm (BR-XCT-010) and saves.

**Alternative and error flows**
- **A1 — Duplicate name** (BR-CAT-003): rejected.
- **A2 — Cancel** (BR-XCT-010): nothing is saved.

**Postconditions**
- The category is visible and offered for records of the types it serves for (BR-CAT-011).

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | yes | 1–30, unique among top-level categories that serve for the same type | — | BR-CAT-003 |
| serves for | enum | yes | income, expense, both | the type being recorded or looked at | BR-CAT-008, BR-CAT-011 |
| nature | enum | yes | none, must, need, want | none | BR-CAT-001 |
| icon | text | yes | app icon set | — | — |

**Acceptance criteria**

- **AC-CAT-002-01 — Create with default nature (BR-CAT-001)**
  Given a user creating an expense category "Pets care" without choosing a nature
  When they confirm
  Then "Pets care" exists with nature none
- **AC-CAT-002-02 — Duplicate ignoring case and accents (BR-CAT-003)**
  Given an expense category "Vivienda"
  When the user creates an expense category "VIVÍENDA"
  Then it is rejected
- **AC-CAT-002-03 — Same name in the other type (BR-CAT-003)**
  Given an expense category "Gifts"
  When the user creates an income category "Gifts"
  Then it is created
- **AC-CAT-002-04 — Cancel (BR-XCT-010)**
  Given a category being created
  When the user cancels and confirms
  Then nothing is created
- **AC-CAT-002-05 — One for both types (BR-CAT-011)**
  Given a user creating "Side job" for income and expenses
  When they confirm
  Then "Side job" is offered and accepted when they record an income and when they record an expense
- **AC-CAT-002-06 — A name for both types is free in both (BR-CAT-003)**
  Given an income category "Tutoring"
  When the user creates "TUTORING" for both types
  Then it is rejected

**Edge cases**
- Name of 30 characters accepted; 31 rejected.

**Traceability:** FR-CAT-002 · BR-CAT-001, BR-CAT-003, BR-CAT-011, BR-XCT-010 · DEC-015, DEC-232

### FR-CAT-003 — Create a subcategory

**Description:** The user creates a subcategory under a category; it inherits the type.

**Actor:** user · **Trigger:** creating a subcategory

**Preconditions**
- The parent is a top-level category.

**Main flow**
1. The user picks the parent and enters name, nature and icon.
2. The system validates (BR-CAT-002, BR-CAT-003, BR-CAT-001), asks to confirm and saves.

**Alternative and error flows**
- **A1 — Parent is a subcategory** (BR-CAT-002): not allowed.
- **A2 — Duplicate among siblings** (BR-CAT-003): rejected.

**Postconditions**
- The subcategory has its parent's type.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| parent | reference | yes | top-level category | — | BR-CAT-002 |
| name | text | yes | 1–30, unique among siblings | — | BR-CAT-003 |
| nature | enum | yes | none, must, need, want | none | BR-CAT-001 |

**Acceptance criteria**

- **AC-CAT-003-01 — Inherits type (BR-CAT-002)**
  Given the expense category "Vehicle"
  When the user creates the subcategory "Tolls" with nature need and confirms
  Then "Tolls" is an expense subcategory of "Vehicle" with nature need
- **AC-CAT-003-02 — No third level (BR-CAT-002)**
  Given the subcategory "Tolls"
  When the user tries to create a subcategory under "Tolls"
  Then it is not allowed
- **AC-CAT-003-03 — Same name under different parents (BR-CAT-003)**
  Given "Insurance" under "Financial expenses"
  When the user creates "Insurance" under "Vehicle"
  Then it is created
- **AC-CAT-003-04 — Default nature (BR-CAT-001)**
  Given a subcategory created without nature
  When it is saved
  Then its nature is none
- **AC-CAT-003-05 — Confirmation (BR-XCT-010)**
  Given a subcategory being created
  When the user declines the confirmation
  Then nothing is created
- **AC-CAT-003-06 — Default names count in both languages (BR-CAT-003)**
  Given the app in English and the default subcategory "Groceries" ("Comestibles" in Spanish) under "Food & drinks"
  When the user creates the subcategory "comestibles" under "Food & drinks"
  Then it is rejected

**Edge cases**
- Creating a subcategory under a hidden category creates it hidden.

**Traceability:** FR-CAT-003 · BR-CAT-001, BR-CAT-002, BR-CAT-003, BR-CAT-011, BR-XCT-010 · DEC-015, DEC-232

### FR-CAT-004 — Edit a category or subcategory

**Description:** Name, nature, icon and what it serves for can change for a category the user created; a default one is not edited (DEC-176). Only the user's own copy changes (BR-CAT-009).

**Actor:** user · **Trigger:** editing

**Preconditions**
- None.

**Main flow**
1. The user changes name, nature, icon or what it serves for of a category they created; on a subcategory, name, nature or icon.
2. The system validates (BR-CAT-003, BR-CAT-007, BR-CAT-011), asks to confirm and saves; the subcategories of a category serve for the same as it.

**Alternative and error flows**
- **A1 — Duplicate** (BR-CAT-003): rejected.
- **A2 — Name, nature or icon of a default entry** (BR-CAT-007, DEC-176): rejected.
- **A3 — A type some record has is left out** (BR-CAT-011): rejected; keeping it for both is suggested.

**Postconditions**
- Existing records show the new name; nature statistics use the new nature for every period.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| name | text | custom entries | 1–30, unique among siblings; not editable on default entries | current | BR-CAT-003, BR-CAT-007 |
| nature | enum | yes | none, must, need, want; not editable on default entries | current | BR-CAT-007 |
| icon | text | yes | app icon set | current | — |
| serves for | enum | yes | income, expense, both; not editable on default entries nor subcategories | current | BR-CAT-011 |

**Acceptance criteria**

- **AC-CAT-004-01 — Rename an own category (BR-CAT-003)**
  Given the category "Rides" created by the user, with expenses
  When the user renames it to "Ride apps" and confirms
  Then its past expenses show "Ride apps"
- **AC-CAT-004-02 — Rename to a sibling's name (BR-CAT-003)**
  Given the own subcategory "Rides" next to the default "Public transport"
  When the user renames "Rides" to "public transport"
  Then it is rejected
- **AC-CAT-004-03 — Cancel (BR-XCT-010)**
  Given an edit in progress
  When the user cancels and confirms
  Then nothing changes
- **AC-CAT-004-04 — Defaults are never edited (BR-CAT-009, DEC-176)**
  Given the default category "Taxi"
  When the user tries to change its name, nature or icon
  Then it is rejected; the user can still hide it or add subcategories to it
- **AC-CAT-004-05 — Name and nature of a default are fixed (BR-CAT-007, DEC-176)**
  Given the default "Taxi" with nature need
  When the user tries to rename it to "Ride apps", or to change its nature to want
  Then it is rejected, and "Taxi" keeps its name in the user's language and its nature
- **AC-CAT-004-06 — Widen what a category serves for (BR-CAT-011)**
  Given the category "Side job" for expenses, with the subcategory "Tips" and expenses in it
  When the user makes "Side job" serve for both and confirms
  Then "Side job" and "Tips" are offered for income too, and their expenses stay as they were
- **AC-CAT-004-07 — A type in use is not left out (BR-CAT-011)**
  Given "Side job" for both types, with an income and an expense in "Tips"
  When the user leaves it only for expenses, or only for income
  Then it is rejected and nothing changes; the same happens to a category with income planned payments that is left only for expenses, and to one in a budget that is left only for income

**Edge cases**
- What an unused category serves for can be changed freely; its subcategories change with it.

**Assumptions**
- Type being fixed after creation is a team proposal.

**Traceability:** FR-CAT-004 · BR-CAT-003, BR-CAT-007, BR-CAT-009, BR-CAT-011, BR-XCT-010 · SRC L279, L283-291; DEC-062, DEC-082, DEC-176, DEC-232

### FR-CAT-005 — Show or hide a category

**Description:** Hidden categories stay on existing records but are not offered for new ones.

**Actor:** user · **Trigger:** switching visibility

**Preconditions**
- None.

**Main flow**
1. The user hides or shows a category or subcategory.
2. The system applies BR-CAT-006; hiding a category hides its subcategories.

**Alternative and error flows**
- **A1 — Showing a subcategory of a hidden category**: not possible until the parent is shown.

**Postconditions**
- Statistics and history are unchanged.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| visible | boolean | yes | — | true | BR-CAT-006 |

**Acceptance criteria**

- **AC-CAT-005-01 — Not offered when hidden (BR-CAT-006)**
  Given the category "Religion" hidden
  When the user chooses a category for a new expense
  Then "Religion" and its subcategories are not offered
- **AC-CAT-005-02 — Kept on history (BR-CAT-006)**
  Given past expenses in "Tithes" and "Religion" hidden
  When the user looks at the spending statistics of that period
  Then those expenses still appear under "Religion"

**Edge cases**
- Editing an old transaction whose category is hidden keeps that category unless changed.

**Assumptions**
- The effect of hiding (BR-CAT-006) is a team proposal.

**Traceability:** FR-CAT-005 · BR-CAT-006 · SRC L286, L291

### FR-CAT-006 — Delete a category or subcategory

**Description:** Only unreferenced categories without subcategories can be deleted.

**Actor:** user · **Trigger:** deleting

**Preconditions**
- None.

**Main flow**
1. The system checks references and subcategories (BR-CAT-004).
2. The system asks to confirm; the user confirms; the category is deleted.

**Alternative and error flows**
- **A1 — In use or with subcategories** (BR-CAT-004): refused, naming what references it and suggesting hiding.

**Postconditions**
- The category no longer exists.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| category | reference | yes | — | — | BR-CAT-004 |

**Acceptance criteria**

- **AC-CAT-006-01 — Delete unused (BR-CAT-004)**
  Given the subcategory "Tolls" never used
  When the user deletes it and confirms
  Then "Tolls" no longer exists
- **AC-CAT-006-02 — Used by a deleted transaction (BR-CAT-004)**
  Given the user's own subcategory "Ride share" used only by a soft-deleted expense
  When the user tries to delete "Ride share"
  Then it is refused and hiding is suggested
- **AC-CAT-006-03 — Has subcategories (BR-CAT-004)**
  Given the user's own category "Pets" with subcategories
  When the user tries to delete "Pets"
  Then it is refused until the subcategories are deleted
- **AC-CAT-006-05 — Defaults are never deleted (BR-CAT-009, DEC-176)**
  Given the default category "Vehicle" or its default subcategory "Taxi"
  When the user tries to delete it
  Then it is rejected and hiding is suggested
- **AC-CAT-006-04 — Confirmation (BR-XCT-010)**
  Given an unused category
  When the user declines the confirmation
  Then it still exists

**Edge cases**
- A category used by a budget's scope or a planned payment is in use.

**Traceability:** FR-CAT-006 · BR-CAT-004, BR-XCT-010 · DEC-020

### FR-CAT-007 — Choose a category for a transaction

**Description:** Most frequent first, then all, with search; a category or one of its subcategories can be picked.

**Actor:** user · **Trigger:** choosing a category

**Preconditions**
- The record's type is known (income or expense).

**Main flow**
1. The system shows up to 5 most frequent visible categories/subcategories of the matching type (BR-CAT-005, BR-CAT-008), then all visible ones.
2. The user searches (BR-XCT-012) or browses; on a category, the user picks the category itself or a subcategory.
3. If it is missing, the user creates it there (FR-CAT-002, or FR-CAT-003 inside a category), starting from the name already typed; once confirmed, it is the one chosen.

**Alternative and error flows**
- **A1 — New user**: the most frequent list is empty and not shown.

**Postconditions**
- The chosen category is set on the record, and nothing else that was being filled changes.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| query | text | no | ≤ 100 | empty | BR-XCT-012 |

**Acceptance criteria**

- **AC-CAT-007-01 — Most frequent (BR-CAT-005)**
  Given in the last 90 days 12 expenses in "Groceries", 8 in "Taxi", 5 in "Fuel", 3 in "Internet", 2 in "Pharmacy, drugstore" and 1 in "Hobbies", and 20 in "Taxi" 120 days ago
  When the user chooses a category for an expense
  Then the most frequent list is "Groceries", "Taxi", "Fuel", "Internet", "Pharmacy, drugstore"
- **AC-CAT-007-02 — Only matching type (BR-CAT-008)**
  Given a user recording an income
  When they look at all categories
  Then only income categories are listed
- **AC-CAT-007-03 — Hidden not offered (BR-CAT-006)**
  Given "Hobbies" hidden
  When the user searches "hobbies"
  Then nothing is listed
- **AC-CAT-007-04 — Search by fragments (BR-XCT-012)**
  Given expense subcategories "TV, streaming" and "Books, audio, subscriptions"
  When the user searches "audio, sub"
  Then only "Books, audio, subscriptions" is listed
- **AC-CAT-007-05 — A missing one is created there (DEC-232)**
  Given a user recording an income of 250,000.00, who searches "Tutoring" and finds nothing
  When they create it with that name and confirm
  Then "Tutoring" exists, is the category of the income, and the amount is still 250,000.00; the same happens in a planned payment, and in a budget it is added to the chosen ones

**Edge cases**
- Ties in frequency are ordered by most recent use.

**Assumptions**
- Size and window of the most frequent list (BR-CAT-005) are team proposals.

**Traceability:** FR-CAT-007 · BR-CAT-005, BR-CAT-006, BR-CAT-008, BR-CAT-011, BR-XCT-012 · SRC L103-107 · DEC-232

### FR-CAT-008 — Income and expense categories

**Description:** Category type restricts where a category can be used.

**Actor:** system · **Trigger:** assigning a category

**Preconditions**
- None.

**Main flow**
1. The system offers only categories that serve for the type of the record (BR-CAT-008, BR-CAT-011).
2. Server-side, a mismatching category is rejected.

**Alternative and error flows**
- **A1 — Mismatch** (BR-CAT-008): rejected.

**Postconditions**
- Every income has a category that serves for income and every expense one that serves for expenses.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| category | reference | yes | serves for the type | — | BR-CAT-008, BR-CAT-011 |

**Acceptance criteria**

- **AC-CAT-008-01 — Budget uses expense categories (BR-CAT-008)**
  Given a user defining a budget's categories
  When they look for "Salary, invoices"
  Then it is not offered
- **AC-CAT-008-02 — Lottery in both types (BR-CAT-008)**
  Given the defaults
  When the user records an income
  Then "Lottery, gambling" under "Income" is offered, and the expense one under "Life & entertainment" is not
- **AC-CAT-008-03 — One for both stays when the type changes (BR-CAT-011)**
  Given an expense being recorded with "Side job", which serves for both types
  When the user changes it to an income
  Then "Side job" is still its category

**Edge cases**
- Changing a transaction from expense to income requires choosing a new category, unless the one it has serves for both.

**Traceability:** FR-CAT-008 · BR-CAT-008, BR-CAT-011 · DEC-015, DEC-232 · SRC L399

### FR-CAT-009 — Choose a category icon

**Description:** A varied icon catalog, browsed by theme, for every category and subcategory.

**Actor:** user · **Trigger:** creating or editing a category or subcategory

**Preconditions**
- None.

**Main flow**
1. The user opens the icon choice; the system shows the catalog grouped by theme (BR-CAT-010).
2. The user picks an icon; the system keeps it as the category's icon after the creation or edit is confirmed.

**Alternative and error flows**
- None.

**Postconditions**
- The category shows the chosen icon wherever it appears.

**Data and validations**

| Input | Type | Required | Bounds | Default | Rule |
|---|---|---|---|---|---|
| icon | text | yes | identifier from the app's catalog | catalog icon of the default, first icon of the theme otherwise | BR-CAT-010 |

**Acceptance criteria**

- **AC-CAT-009-01 — Catalog by theme (BR-CAT-010)**
  Given the user creates a category
  When the user opens the icon choice
  Then at least 120 icons are offered, grouped in at least 10 themes
- **AC-CAT-009-02 — Works offline (BR-XCT-014)**
  Given the device has no connectivity
  When the user changes the icon of "Groceries" and confirms
  Then the new icon is shown at once and uploaded later with the other pending changes
- **AC-CAT-009-03 — Theme version (BR-XCT-015)**
  Given the feminine theme
  When the user opens the icon choice
  Then every icon of the catalog is shown in its feminine version

**Edge cases**
- An icon may be used by several categories.

**Assumptions**
- The minimum of 120 icons and 10 themes is a team proposal.

**Traceability:** FR-CAT-009 · BR-CAT-010, BR-XCT-014, BR-XCT-015 · DEC-062, DEC-063
