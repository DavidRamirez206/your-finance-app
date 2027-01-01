# AUT — Authentication & user profile: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-AUT-001 — Login and registration

- **Where:** Login and registration screens.
- **Detail:** Before logging in, and in every step of the registration, the languages are at the top, named in the language of the app ("English" and "Spanish", or "Inglés" and "Español") and with the current one marked; one touch changes it (DEC-228, DEC-323). Registration asks for the password twice. Login offers "forgot password". Opening the app shows an animated intro in the style of Duolingo (see UI-XCT-004). After a session that ended by itself, a notice over the fields says so, with how many changes were not sent and that another account discards them; the email of the account is already written (DEC-274).
- **Source:** SRC L444-448; DEC-163, DEC-228, DEC-274, DEC-323
- **Related:** FR-AUT-001, FR-AUT-004, FR-AUT-011, FR-AUT-016, BR-AUT-003
- **Layout (DEC-163):** Registration in three steps with a progress bar: names; email and password twice; country and local currency. Country from every country, searchable, the device's country preselected; local currency from the offered currencies, searchable, suggested by the country. The animated intro waits for the logos (phase 6, step 15).

### UI-AUT-002 — Email verification notice

- **Where:** After registration.
- **Detail:** A message asks the user to verify the email and to also check the spam folder, with an option to resend the email.
- **Source:** SRC L446
- **Related:** FR-AUT-002, FR-AUT-003

### UI-AUT-003 — Placing the profile photo in its circle

- **Where:** Setting the profile photo.
- **Detail:** The photo is shown inside a circular frame. When it is larger than the frame, the user drags it to choose which part shows inside the circle, as when placing a profile photo on a social network; the photo cannot be dragged so far that the circle shows empty space. The part chosen is what is cropped and stored, and the photo is always shown in a circle.
- **Source:** DEC-100
- **Related:** FR-AUT-014, BR-AUT-011
- **Open points:** Whether pinching to zoom is also offered, to be settled in phase 6.

### UI-AUT-004 — First download

- **Where:** After logging in for the first time on a phone, until the data of the account is there. Never when the app is opened with the data already on the phone.
- **Detail:** "Preparing your finances…" under an animation of the app's own: a coin that climbs a few bars in the colors of the theme, each a little higher, and starts over. Below, a bar goes from 0 to 100 % with its figure beside it; it moves with what has really arrived and is seen full before the home opens, whole. It is already in the language, the theme and the mode of the account: what was there while logging in stays until they come, 2 seconds at most. When the server does not answer for 4 seconds a line says so and an action lets the user go in while the rest arrives. With the animations removed the coin rests on the last bar and the bar jumps to each value.
- **Source:** DEC-322
- **Related:** FR-AUT-017, NFR-PERF-006
