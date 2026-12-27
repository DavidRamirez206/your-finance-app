# CAT — Categories & subcategories

> Requirements catalog for the categories and subcategories domain.
> Source: client meeting notes. Line references (`SRC Lnn`) point to that document.

## Scope

The default category catalog, custom categories and subcategories, their type and nature, visibility,
deletion, and choosing a category for a transaction. How categories feed statistics is in STA.

## Functional requirements

### FR-CAT-001 — Default catalog

- **Statement:** Every new user starts with the default catalog of categories and subcategories listed in "Default catalog", each with type, nature and icon.
- **Source:** SRC L279-419; DEC-015
- **Status:** assumed
- **Assumption:** Names come from the source without its junk entries and empty bullets (DEC-015). Natures other than those the source gives (Food & drinks and three of its subcategories) are a team proposal; icons are defined in the screens phase.
- **Rules:** BR-CAT-001, BR-CAT-007
- **Screen notes:** UI-CAT-002

### FR-CAT-002 — Create a category

- **Statement:** The user can create a category with a name, what it serves for (income, expense or both), a nature and an icon, after confirming.
- **Source:** DEC-015, DEC-232
- **Status:** confirmed
- **Rules:** BR-CAT-001, BR-CAT-003, BR-CAT-011, BR-XCT-010

### FR-CAT-003 — Create a subcategory

- **Statement:** The user can create a subcategory under any category, with a name, a nature and an icon; it serves for the same as its category.
- **Source:** DEC-015, DEC-232
- **Status:** confirmed
- **Rules:** BR-CAT-001, BR-CAT-002, BR-CAT-003, BR-CAT-011, BR-XCT-010

### FR-CAT-004 — Edit a category or subcategory

- **Statement:** The user can edit, after confirming, the name, nature and icon of a category or subcategory they created, and what a category they created serves for; a default one is not edited. The change affects only that user.
- **Source:** SRC L279, L283-291; DEC-062, DEC-082, DEC-176, DEC-232
- **Status:** confirmed
- **Rules:** BR-CAT-003, BR-CAT-007, BR-CAT-009, BR-CAT-011, BR-XCT-010

### FR-CAT-005 — Show or hide a category

- **Statement:** The user can hide or show any category or subcategory.
- **Source:** SRC L286, L291
- **Status:** confirmed
- **Rules:** BR-CAT-006

### FR-CAT-006 — Delete a category or subcategory

- **Statement:** The user can delete a category or subcategory that nothing references, after confirming.
- **Source:** DEC-020
- **Status:** confirmed
- **Rules:** BR-CAT-004, BR-XCT-010

### FR-CAT-007 — Choose a category for a transaction

- **Statement:** When choosing a category, the user sees the most frequently used ones and then all of them, can search, and picks either a category or one of its subcategories. A missing one can be created there, with the name already typed, and stays chosen without losing what was being recorded.
- **Source:** SRC L103-107; DEC-232
- **Status:** confirmed
- **Rules:** BR-CAT-005, BR-CAT-006, BR-CAT-008, BR-CAT-011, BR-XCT-012
- **Screen notes:** UI-CAT-001

### FR-CAT-008 — Income and expense categories

- **Statement:** Every category serves for income, for expenses or, when the user created it so, for both, and only categories that serve for the type of a transaction or planned payment are offered for it.
- **Source:** SRC L399; DEC-015, DEC-232
- **Status:** confirmed
- **Rules:** BR-CAT-008, BR-CAT-011

### FR-CAT-009 — Choose a category icon

- **Statement:** When creating or editing any category or subcategory, default ones included, the user picks an icon for it from the app's catalog, browsing it by theme.
- **Source:** DEC-062, DEC-063
- **Status:** confirmed
- **Rules:** BR-CAT-010, BR-XCT-014, BR-XCT-015

## Business rules

### BR-CAT-001 — Nature

- **Rule:** Nature is one of none, must, need, want. A subcategory has its own nature. New categories and subcategories default to "none".
- **On violation:** —
- **Source:** SRC L280, L285, L291-296
- **Status:** assumed
- **Assumption:** The values and per-subcategory nature come from the source; the default for new ones is a team proposal.
- **Applies to:** FR-CAT-001, FR-CAT-002, FR-CAT-003

### BR-CAT-002 — Two levels

- **Rule:** The hierarchy has exactly two levels: categories and subcategories. A subcategory cannot have subcategories.
- **On violation:** —
- **Source:** SRC L107, L281
- **Status:** confirmed
- **Applies to:** FR-CAT-003

### BR-CAT-003 — Category names

- **Rule:** Names have 1–30 characters with spaces counted, and are unique among siblings that serve for the same type (ignoring letter case and accents); the name of one for both types is unique in both. Subcategories of different categories may share a name. A default sibling counts with both its English and its Spanish name, whatever language the app is in.
- **On violation:** The category is not saved.
- **Source:** DEC-023, DEC-034, DEC-084, DEC-232
- **Status:** assumed
- **Assumption:** Length and uniqueness are team proposals.
- **Applies to:** FR-CAT-002, FR-CAT-003, FR-CAT-004

### BR-CAT-004 — Categories in use cannot be deleted

- **Rule:** A category or subcategory cannot be deleted while a transaction (including soft-deleted ones), planned payment, budget or part of a shared expense (DEC-250) references it. A category with subcategories cannot be deleted until its subcategories are deleted.
- **On violation:** Deletion is refused, naming what references it; hiding is suggested.
- **Source:** DEC-020, DEC-250
- **Status:** confirmed
- **Applies to:** FR-CAT-006

### BR-CAT-005 — Most frequent categories

- **Rule:** The most frequent list shows up to 5 categories or subcategories that serve for the type, the ones most used in the user's transactions of that type in the last 90 days.
- **On violation:** —
- **Source:** SRC L107; DEC-232
- **Status:** assumed
- **Assumption:** The size and the 90-day window are team proposals.
- **Applies to:** FR-CAT-007

### BR-CAT-006 — Hidden categories

- **Rule:** Hidden categories and subcategories are not offered for new transactions, planned payments or budgets, but stay on existing records, in history and in statistics. Hiding a category hides its subcategories.
- **On violation:** —
- **Source:** SRC L286
- **Status:** assumed
- **Assumption:** The source names the switch without describing its effect.
- **Applies to:** FR-CAT-005, FR-CAT-007

### BR-CAT-007 — Default names follow the language

- **Rule:** Default categories and subcategories are never renamed and their nature never changes: their name always comes from the catalog, in the user's current language. User-created names are shown as written.
- **On violation:** A change of the name or the nature of a default category or subcategory is rejected.
- **Source:** SRC L276, L448; DEC-082
- **Status:** confirmed
- **Applies to:** FR-CAT-001, FR-CAT-004

### BR-CAT-008 — Category type matches transaction type

- **Rule:** Income and income planned payments use categories that serve for income; expenses, expense planned payments and budgets use categories that serve for expenses. Transfers have no category (BR-TRX-024).
- **On violation:** Categories that serve only for the other type are not offered.
- **Source:** DEC-015, DEC-232
- **Status:** confirmed
- **Applies to:** FR-CAT-007, FR-CAT-008

### BR-CAT-009 — Category changes are per user

- **Rule:** Each user has an own copy of the default catalog; editing, hiding or deleting a default category or subcategory changes only that user's copy.
- **On violation:** —
- **Source:** DEC-062
- **Status:** confirmed
- **Applies to:** FR-CAT-001, FR-CAT-004

### BR-CAT-010 — Category icon catalog

- **Rule:** The app offers at least 120 category icons grouped in at least 10 themes (for example food, transport, home, health, education, leisure, shopping, finance, travel, family and pets, work, others). Default categories use icons from the same catalog. All these icons have a neutral and a feminine version (BR-XCT-015).
- **On violation:** —
- **Source:** DEC-062
- **Status:** assumed
- **Assumption:** "A varied amount" is decided; the minimum numbers and the themes are team proposals.
- **Applies to:** FR-CAT-009

### BR-CAT-011 — What a category serves for

- **Rule:** A category the user created serves for income, for expenses or for both, and its subcategories for the same. In a record it always has the type of that record. The user can change it at any time, but a type is not left out while a transaction (including soft-deleted ones), a planned payment or a budget of that type uses the category or one of its subcategories; a budget counts as an expense. Default categories keep the type of the catalog.
- **On violation:** The change is refused and keeping it for both is suggested.
- **Source:** DEC-232
- **Status:** confirmed
- **Applies to:** FR-CAT-002, FR-CAT-003, FR-CAT-004, FR-CAT-008

## Default catalog

Type E = expense, I = income. Nature: — none, M must, N need, W want. Natures marked * come from the
source; the rest are proposed.

| Category | Spanish (source) | Type | Nature | Subcategories (nature) |
|---|---|---|---|---|
| Food & drinks | Comida y bebidas | E | N* | Bar, café (W*); Groceries (N*); Restaurant, fast food (W*) |
| Shopping | Compras | E | W | Pharmacy, drugstore (N); Electronics, accessories (W); Home, garden (W); Jewelry, accessories (W); Pets, animals (N); Kids (N); Stationery, tools (W); Gifts, joy (W); Clothes & shoes (W); Health & beauty (N); Free time (W) |
| Housing | Vivienda | E | M | Rent (M); Energy, utilities (M); Mortgage (M); Maintenance, repairs (N); Property insurance (M); Services (N) |
| Transportation | Transporte | E | N | Flights (long distance) (W); Taxi (W); Public transport (N); Business trips (N) |
| Vehicle | Vehículo | E | N | Rentals (W); Fuel (N); Parking (N); Leasing (M); Vehicle maintenance (N); Vehicle insurance (M) |
| Life & entertainment | Vida y entretenimiento | E | W | Alcohol, tobacco (W); Wellness, beauty (W); Charity, donations (W); Health care, doctor (N); Culture, sport events (W); Active sport, fitness (W); Education, personal development (N); Life events (W); Books, audio, subscriptions (W); Lottery, gambling (W); Hobbies (W); TV, streaming (W); Holidays, trips, hotels (W) |
| Religion | Religión | E | — | Tithes (—); Offerings (—); Vows (—); Events (—) |
| Communication, PC | Comunicación, PC | E | N | Internet (N); Postal services (N); Software, apps, games (W); Phone, mobile (N) |
| Financial expenses | Gastos financieros | E | M | Advisory (N); Charges, fees (M); Taxes (M); Fines (M); Alimony (M); Loans, interest (M); Insurance (M) |
| Investments | Inversiones | E | — | Savings (—); Real estate (—); Collections (—); Financial investments (—); Vehicles, chattels (—) |
| Income | Ingresos | I | — | Checks, coupons, meal vouchers; Dues and grants; Rental income; Interest, dividends; Lottery, gambling; Alimony; Loans, rental; Refunds (tax, purchases); Gifts; Salary, invoices; Sale |

## NFR candidates

None found in the source for this domain.

## Referenced from other domains

| ID | Domain | Why it matters here |
|---|---|---|
| BR-TRX-024 | Transactions | Transfers have no category. |
| BR-STA-012 | Statistics | How nature is used in spending statistics. |
| BR-ACC-016 | Accounts | Interest is recorded in "Loans, interest". |
