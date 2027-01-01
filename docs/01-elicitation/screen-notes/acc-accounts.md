# ACC — Accounts: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-ACC-001 — Account detail

- **Where:** Account detail.
- **Detail:** A horizontal container with name, logo, and account type. "The balance is off" asks what the account really holds and says which movement is missing (FR-ACC-029). An account lists its debit cards and the credit cards paid from it, these with what they owe, each leading to its own screen; a credit card has the container of its handling fee (UI-ACC-005) and "Record cashback", which asks for the amount the bank credited (DEC-273) and says how the next payments change. A credit card has next what its debt costs (UI-ACC-008), with the button to pay it (UI-ACC-013), another that leads to its installments, and the sentence that says that paying it is not an expense (DEC-236). With the days of the card, it also has what the last statement still asks for, until when it is paid, in red once it is late, and the next cut-off (DEC-268). Below it, the 30-day balance chart. Below the chart, the 5 most recent transactions and a "Show more" option at the bottom left that opens the history filtered by the account.
- **Source:** SRC L18-20; DEC-235, DEC-236, DEC-268, DEC-273, DEC-281, DEC-301, DEC-307, DEC-310
- **Related:** FR-ACC-008, FR-ACC-023, FR-ACC-037, BR-ACC-017

### UI-ACC-002 — New account form

- **Where:** New account screen.
- **Detail:** Divided into sections: main (name, description, initial balance, currency, color, type), notifications (two switches), actions (exclude from statistics switch). No type comes chosen, and the picker of any other color opens only when asked (DEC-259). Every item of every section has a short description of what it represents; under the types, what the chosen one is for; bonus, insurance and investment are not among them, unless the account being edited has that type (DEC-310). A new savings, checking or general account has a section to create its debit card with it: a switch, its name and its handling fee. A credit card asks for what is owed now as a positive amount and for the type of its rate before the rate, whose equivalent is shown under it; the rate of its cash advances is behind a switch (DEC-275). It asks, optionally, for its cut-off and payment days, each touched on a calendar of 31 days (DEC-268, DEC-276), and has a section with the account it is paid from and, when it is new, its handling fee: a switch, the amount, the first payment and how often. In a new account, "Debit card" is beside the types and opens a sheet that explains what it is and asks for its name and for its account: one of the user's, or a new one that opens in this form with the card in it (DEC-247). Without a savings, checking or general account the sheet says that one is needed first and has no way to save.
- **Source:** SRC L22-26, L49-58; DEC-235, DEC-247, DEC-248, DEC-268, DEC-275, DEC-276, DEC-310
- **Related:** FR-ACC-001, FR-ACC-022, FR-ACC-025, FR-XCT-008

### UI-ACC-003 — Custom color picker

- **Where:** Color selection.
- **Detail:** Default color swatches plus a custom HSV color picker made of: a saturation/brightness area with a white circle marker, a horizontal hue slider, a code field that takes hexadecimal or red, green and blue values, with a preview swatch, and an eyedropper tool in the bottom right corner to pick a color from the screen.
- **Source:** SRC L36-45; DEC-276
- **Related:** FR-ACC-003
- **Open points:** The default palette is to be specified by the client (SRC L36).

### UI-ACC-004 — Account list and selection

- **Where:** Accounts list reached from the accounts card or the navigation.
- **Detail:** Lists every account with its icon and its type under "Accounts" and, apart, the cards under "Cards": the debit ones with their account and what is owed of their fee, the credit ones with what they owe, and a way to add each kind. The search finds both; from the accounts card, it allows choosing the accounts shown on the home. Under the balance of an account with money in pockets, how much is there. The total says that what is owed in cards and loans is taken off.
- **Source:** SRC L13, L80, L185; DEC-235, DEC-247, DEC-321
- **Related:** FR-ACC-007, FR-HOM-008

### UI-ACC-005 — Debit card and handling fee

- **Where:** Detail of a debit card, and detail of a credit card for the container of the fee.
- **Detail:** The name of the card, its account with its balance and a link to it. A container with the handling fee: how often, its amount, the next date and, when some is owed, how many charges, their sum in large figures, how many of them the money covers and a button to pay them; a sentence says that what is not paid adds up. From it the fee is changed, removed, or its payments are seen, where one can be skipped. Without a fee, what it is and a button to add it. At the bottom, edit and delete the card.
- **Source:** DEC-247, DEC-248
- **Related:** FR-ACC-022, FR-ACC-025, FR-ACC-026

### UI-ACC-006 — Pockets

- **Where:** Detail of a general, cash, checking or savings account.
- **Detail:** Under the balance, how much is available and how much is in pockets. A container with each pocket: icon in its color, name and what it holds, and a button to add another; without any, what they are for. Choosing one opens it: what it holds, buttons to put money in and take it out, its history with dates, and edit and delete. The form offers the color of the account before those of the theme, with the name of the account (DEC-326). It has a switch to take part of each new income, with the usual percentages at a touch and a field for another; an income says, before it is saved, how much goes to the pockets. Deleting a pocket with money says so and leaves everything ready to take it out. When an amount does not fit because the money is in pockets, the message says to take it out first.
- **Source:** DEC-253, DEC-278, DEC-279, DEC-309, DEC-326
- **Related:** FR-ACC-027, FR-ACC-028, FR-GOL-001

### UI-ACC-007 — How the bank charges

- **Where:** Detail of a credit card.
- **Detail:** "How your bank charges" opens a panel that says that most cards need no change. It has the two ways the installments can go, each with an example in one line; a switch for the first payment without interest; how many installments the bank sets for cash advances, for purchases in another currency and for the other purchases, where empty is "I choose each time"; and a switch for the interest of a purchase in one installment. When something pending would change, a switch asks whether it is calculated again and shows what the next payment becomes. A card with installments from before has, in its detail, the question "Does your bank charge you the same every month?" with "Yes, the same" and "No, it goes down". When a purchase or a cash advance is recorded with other installments than the card remembers, a switch offers to always use them on this card.
- **Source:** DEC-295
- **Related:** FR-ACC-033, FR-ACC-034

### UI-ACC-008 — What the debt of a card costs

- **Where:** Detail of a credit card, right below its header, also when it owes nothing.
- **Detail:** First, large, the minimum payment with "Change" (UI-ACC-014) beside it while a closed statement asks for it, "Until" and its date, or that it is late, and "The next one will be", with "Pay card" (UI-ACC-013). When the user said what the statement asks for, a sentence says how much more or less interest, or how much late interest, it has. Then, one per line, what is owed, with how much of it is in installments and how much is not when it has both, "Interest expected to be paid", "Interest paid", "Saved by paying ahead" only when there is something saved, and the total. A short text says that the interest expected is that of what is in 2 or more installments when the minimum is always paid, and that the statement of the bank prevails. "See by purchase" opens a list with a container for each purchase and cash advance: its name, how many installments are left and of how much, when the last one is, and the same figures; choosing one opens its installments. At the end, what is owed without installments. A card without its days says that with them it can tell until when to pay.
- **Source:** DEC-296, DEC-301, DEC-304
- **Related:** FR-ACC-035, FR-ACC-036, FR-ACC-023, FR-ACC-030, FR-ACC-042, FR-ACC-043

### UI-ACC-009 — Installments of what a card already owed

- **Where:** Form of a new credit card that owes something, after its rate and its days, which its installments are calculated with; "By purchase" (UI-ACC-008), in what is owed without installments; the detail of the card, while the debt it was created with has nothing said; and the detail of a purchase or cash advance recorded in one installment.
- **Detail:** In the form, one more field that can be left empty: "How much did you pay the last time?". As soon as it can be calculated, a sentence says how many installments are left, of how much, and their interest, with a switch "I already paid the one of" and the date. "They are several purchases or cash advances" hides that field and, once the card is saved, opens "By purchase". In the other places "Pay in installments" opens a sheet with how much —already written, with "All" once it is changed—, what is paid each month and how many installments are left —typing one calculates the other—, the switches "Interest" and "I already paid the one of", and how the next payments change. Whether it is a purchase or a cash advance is asked only when the card has another rate for the second. "More options" shows another monthly rate and a name, which can be left empty. The notice of the result offers to undo it, and what has no installment paid can also be taken back from its installments (UI-ACC-010).
- **Source:** DEC-297
- **Related:** FR-ACC-038, FR-ACC-011, FR-ACC-036

### UI-ACC-010 — Other installments

- **Where:** Detail of the planned payment of the installments of a credit card, which "By purchase" (UI-ACC-008) and "See its installments", in the detail of the purchase, open.
- **Detail:** "Change installments" opens a sheet with how many are left, already written, and the switch "Interest", with its monthly rate; another one is under "More options". Below, how much each one is and the interest in total, as they are now. When a closed statement already has one, or it is overdue, a sentence says its date and that it does not change. As something changes, the sheet says how much more interest there is, or how much is saved, and how the next payments of the card change. A single one without interest says that it is left without installments and is paid whole. The button of the sheet is the confirmation. While none was paid, "Take out of installments" is below it and asks first. When everything left was already charged, a message says so instead of opening the sheet.
- **Source:** DEC-298
- **Related:** FR-ACC-039, FR-ACC-038

### UI-ACC-011 — All in a new term

- **Where:** End of "By purchase" (UI-ACC-008), while the card owes something.
- **Detail:** "Put everything in a new term" opens a sheet that says how much is owed and to do it once the bank has agreed. It asks for the number of installments, with 12, 24 and 36 at hand, and says the average rate; another one is under "More options". Below, how much is paid each month and until when, the interest in total, how much more or less it is than now, and how the next payments change. When something was free of interest, a sentence says that it starts to have it. It asks before doing it.
- **Source:** DEC-299
- **Related:** FR-ACC-040, FR-ACC-036

### UI-ACC-012 — Another rate or other days

- **Where:** Saving the form of a credit card (UI-ACC-002) with another rate or other days, when something it has in installments follows them.
- **Detail:** A sheet takes the place of the usual question. When the rate changed, "What is the new rate for?" with "Only what is new", chosen, and "Also what I already owe", each with a short text; with the second one, how much more or less interest there is and how the next payments change, and a sentence when some have another rate and keep it. When the days changed, a sentence says on which day of the month the installments left are paid and from which date, and another one, when something was already charged, that it is paid on the date of its statement. The button of the sheet is the confirmation. When nothing in installments follows the change, the usual question is asked.
- **Source:** DEC-300
- **Related:** FR-ACC-041, FR-ACC-009

### UI-ACC-013 — Pay card

- **Where:** "Pay card" in what the debt of a card costs (UI-ACC-008), while it asks for something; also from a transfer to it (UI-TRX-004) and from one of its installments (UI-PLN-002).
- **Detail:** A sheet with the amount, already the minimum payment, and two shortcuts with their figures: "Minimum", with until when it is paid, and "Everything today". With another amount it asks why, with cards. "That is what the bank charged" says how the amount is read: more or less interest, late interest, or only the interest, which makes the debt last a month more; it is there when the amount is above, and below only when it can be read. When the user had said what the statement asks for (UI-ACC-014), the minimum payment is that amount and the interest is told from it, and one that has nothing else than what was calculated says so. When the difference is too much to be interest it says that something is not recorded, and paying waits for it. When the amount shows another way of charging (BR-ACC-048), the first card, already chosen, is "My bank always charges like this", with that way in a few words, and the one of what the bank charged is called "Only this time". Below, the other card is "I pay a part", with how much is missing. Above, "Finish sooner" and "Pay less each month", each with the interest it saves, and, when more than one debt can go down, which one, with the one of the highest rate chosen; above everything that is owed, only "Leave it in my favor". What the bank charged is the first card and is chosen when the difference is at most 0.5 %, or when something is overdue and what is above can be interest; otherwise it is the last one, and "Finish sooner" or "I pay a part" is chosen. With something overdue, a sentence says how much it is, about how much late interest it can have and to give the amount of the statement. Then the account that pays, already proposed, its balance and, when it is in another currency, what leaves it. At the end, how the next payments change, or that nothing is owed. The button of the sheet is the confirmation, and the notice of the result offers to undo it.
- **Source:** DEC-301, DEC-302, DEC-303, DEC-304, DEC-306, DEC-308
- **Related:** FR-ACC-042, FR-ACC-023, FR-ACC-024, FR-ACC-043, FR-ACC-044

### UI-ACC-014 — What the statement asks for

- **Where:** "Change" beside the minimum payment, in what the debt of a card costs (UI-ACC-008), while its last closed statement asks for something.
- **Detail:** A sheet that asks how much the statement asks for, with until when it is paid, the amount that the card shows now and a hint that says where to look for it. With another amount a sentence says what the difference with what was calculated is: more or less interest, late interest, or only the interest of a debt; when it cannot be interest, the field says that something is not recorded, and saving waits for it. When the amount shows another way of charging (BR-ACC-048), two cards take the place of the sentence: "My bank always charges like this", already chosen, and "Only this time", as in UI-ACC-013. Then how the next payments change. "Save" is the confirmation. When the user had already said another amount, the sentence is there from the start and "Use what was calculated", with its figure, takes it away.
- **Source:** DEC-304, DEC-306
- **Related:** FR-ACC-043, FR-ACC-035, FR-ACC-044
