# SET — Settings, security & privacy: screen notes

> UI details from the client meeting, parked for the screens phase.
> They describe presentation only; the rules behind them are in the domain catalog.

### UI-SET-001 — Settings screen

- **Where:** Settings.
- **Detail:** Section "General": user profile (name, last name, username, email, profile icon, language, feminine or neutral theme, log out), Accounts, Categories, Tags. Section "Other settings": Notifications, Security, Advanced settings (number format, month start day), Personal data and privacy (documents to review; email and message settings; data portability with the two deletion options), About YourFinanceApp.
- **Source:** SRC L270-279, L420-442; DEC-229
- **Related:** FR-SET-002, FR-SET-004 to FR-SET-011, FR-AUT-008 to FR-AUT-011

### UI-SET-002 — Month start day selector

- **Where:** Advanced settings.
- **Detail:** A carousel to choose a day between 1 and 31.
- **Source:** SRC L428
- **Related:** FR-SET-005

### UI-SET-003 — Appearance switches

- **Where:** Side menu, appearance settings and profile.
- **Detail:** In the side menu, switches for the dark mode and hide amounts. In the appearance settings, a three-way choice for the mode (light, dark, automatic). In the profile, the switch of the feminine theme and, while it is on, its variants and, in dark mode, the color of the texts (DEC-181).
- **Source:** SRC L267-269; DEC-064, DEC-229
- **Related:** FR-SET-001, FR-SET-002, FR-SET-003

### UI-SET-004 — Theme palettes

- **Where:** Every screen and chart.
- **Detail:** Proposed series colors, in this fixed order, checked for color-blind separation between neighbors and for contrast against each surface. Neutral (strong): light on `#ffffff` — `#257de0` blue, `#f47230` orange, `#00b894` aqua, `#f2a600` yellow, `#ee7fac` pink, `#008a17` green, `#6a4ce2` violet, `#945820` brown; dark on `#191919` — `#338ced`, `#e76624`, `#00a888`, `#d28e05`, `#e24d8b`, `#0aac23`, `#9887ef`, `#ae703a`. Red is left out of the series because it is kept for alerts. Feminine (vivid pastel): light on `#fff8fa` — `#f57597` rose, `#56acf0` sky, `#56d298` mint, `#a689f1` lavender, `#f7945a` peach, `#30c8cf` aqua, `#d0b337` butter, `#dd71c8` orchid; dark on `#1e1a1f` — `#e26c8c`, `#499fe3`, `#41b47f`, `#997fde`, `#df7f44`, `#05adb4`, `#b59a26`, `#c562b2`. Feminine backgrounds and highlights use light pastel tints (light: `#ffe2e8`, `#daeeff`, `#ece7ff`, `#d8f3e3`, `#ffe5d7`; dark: `#462930`, `#213549`, `#342e47`, `#1d3a2b`, `#452c1d`). On light surfaces the feminine series colors and four neutral ones stay below 3:1 contrast, so charts always show a legend and labels or a value list.
- **Source:** DEC-065
- **Related:** FR-SET-002, FR-STA-001

### UI-SET-005 — Default palette for chosen colors

- **Where:** Color choice for accounts, tags, goals and groups.
- **Detail:** Twenty proposed colors per theme, offered first; any custom color stays possible. Each color has its text color chosen by design (shown in brackets: B black, W white); custom colors follow the automatic rule of BR-XCT-016. Neutral (strong): `#d73337` red (W), `#ec6f00` orange (W), `#f5a400` amber (W), `#e7c100` yellow (W), `#8ab700` lime (W), `#00943e` green (W), `#00917d` teal (W), `#009bab` cyan (W), `#0094ce` sky (W), `#0065d2` blue (W), `#4449c6` indigo (W), `#7544cd` violet (W), `#8c2faf` purple (W), `#c72da2` magenta (W), `#d8488c` pink (W), `#945820` brown (W), `#c1a681` sand (B), `#576574` slate (W), `#2f3338` graphite (W), `#b9bec4` silver (B). Feminine (pastel): `#fda19a` coral (W), `#ffb286` apricot (W), `#fbc77c` honey (B), `#f7dd7d` lemon (B), `#c4e785` pistachio (B), `#8fe1a1` mint (B), `#85decd` seafoam (B), `#7bd9e3` aqua (W), `#85cff3` sky (W), `#8cbaf7` cornflower (W), `#9dabf7` periwinkle (W), `#bda8fc` lavender (W), `#d79df0` lilac (W), `#f292d3` orchid (W), `#f6a0c1` rose (W), `#c39b81` mocha (W), `#f8eace` cream (B), `#bbc5d5` mist (W), `#985593` plum (W), `#c94f7c` berry (W). The feminine text colors are provisional (Q-SET-002). A color chosen in one theme is kept when the theme changes. The color picker and the code field show a sample text on the chosen color, in white or black as BR-XCT-016 decides, updated while the user moves the picker.
- **Source:** DEC-066, DEC-067, DEC-068, DEC-069, DEC-070
- **Related:** FR-ACC-003, FR-TAG-001, FR-GOL-001, FR-GRP-001

### UI-SET-006 — Interface colors per theme and mode

- **Where:** Every screen.
- **Detail:** Proposed roles (light / dark). Neutral: background `#f6f7f9` / `#121212`; surface `#ffffff` / `#1c1c1e`; alternative surface `#eef0f3` / `#2a2a2d`; outline `#d5d9df` / `#3a3a3e`; text `#1a1a1a` / `#efefef`; secondary text `#5f6670` / `#a3a3a8`; accent `#0065d2` with white text / `#5aa2ff` with black text; accent background `#e3eefc` / `#16304f`. Feminine: background `#fff8fa` / `#1e1a1f`; surface `#ffffff` / `#2a2329`; alternative surface `#ffeef3` / `#352c35`; outline `#f1d3dd` / `#4a3d48`; text `#3a2a30` / `#f3e9ee`; secondary text `#7a6670` / `#b3a3ab`; accent `#d94f7f` with black text / `#f57597` with black text; accent background `#ffe2e8` / `#462930`. Fixed meanings, the same in both themes (BR-SET-010): income `#007a38` / `#4cc970`; expense `#c62828` / `#ff6b6b`; warning `#9a5b00` / `#f5b83d`. Every text color reaches 4.5:1 on the backgrounds and surfaces of its mode.
- **Source:** DEC-066
- **Related:** FR-SET-001, FR-SET-002
