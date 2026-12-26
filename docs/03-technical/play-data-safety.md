# Google Play data safety form

What to declare in Play Console → App content → Data safety, from what the app and its backend actually
do, friends and shared things included (DEC-218); there are no messages between users (DEC-217). Review it
again whenever a feature collects something new. The privacy policy says the same
(`app/src/main/assets/legal/` in the Android repository).

## General answers

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share user data? | Yes, collects | Accounts and personal finances |
| Is all data encrypted in transit? | Yes | HTTPS only in release builds (NFR-SEC); the local database is encrypted too (ADR-0011) |
| Can users ask for their data to be deleted? | Yes, in the app | Delete all data, delete the profile (FR-SET-009, FR-SET-010) |
| Is data shared with third parties? | No | Firebase, Render and Supabase process data on our behalf (service providers), which Play does not count as sharing. What a user shares with friends is an action the user starts and expects, which Play does not count either |

## Data types collected

| Play category | Data type | Required or optional | Purposes | Where it comes from |
|---|---|---|---|---|
| Personal info | Name | Required | Account management, app functionality | Profile |
| Personal info | Email address | Required | Account management | Sign-in (Firebase Authentication) |
| Personal info | User IDs | Required | Account management, app functionality | Username, account id |
| Personal info | Other info | Optional | App functionality | Country, local currency, profile icon |
| Financial info | Other financial info | Required | App functionality | Accounts, balances, transactions, debts, installments, budgets, goals, the name given to a debit card (no card or bank account numbers are asked for) |
| Photos and videos | Photos | Optional | App functionality | Profile photo (one per user) |
| App activity | Other user-generated content | Optional | App functionality | Notes, tags, shopping lists, names of shared things, reports of other users |
| App activity | App interactions | Required | App functionality | Days the app was opened, for the streak (DEC-158) |
| App info and performance | Crash logs | Required | Analytics (stability) | Firebase Crashlytics, scrubbed: no ids, emails, amounts or user text (ADR-0019) |
| App info and performance | Diagnostics | Required | Analytics (stability) | Device model, Android version, app version in crash reports |
| Device or other IDs | Device or other IDs | Required | App functionality, analytics | Push token and installation id (ADR-0012); Crashlytics installation id |

Processed only on the phone, so not declared: the advice about the user's finances (DEC-238) and the figures of the
widgets (BR-HOM-007). Neither is sent to anyone.

Not collected: precise or approximate location (only the time zone, which Play does not list), contacts,
calendar, health, audio, files, web browsing, purchase history of the store.

## Before submitting

- The privacy policy URL is required in the form and in the store listing. It is public in the Android
  repository once merged into `master`:
  - Spanish: https://github.com/DavidRamirez206/your-finance-app-android/blob/master/app/src/main/assets/legal/privacy.es.md
  - English: https://github.com/DavidRamirez206/your-finance-app-android/blob/master/app/src/main/assets/legal/privacy.en.md
- Messages are not declared: users do not write to each other (DEC-217).

## Target audience and content rating

- Target audience: 13-15, 16-17 and 18 and over (DEC-216); the App does not appeal to children unintentionally; no ads.
- Content rating questionnaire: category "All other app types"; users interact and share information with friends (accounts, lists, groups, goals, debts): answer Yes to user interaction and to sharing information between users; users can be blocked and reported, and there is no chat. The rest is No (no age-restricted products, no location sharing, no digital purchases, no rewards).
