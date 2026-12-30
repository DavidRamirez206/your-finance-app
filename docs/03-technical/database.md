# Database

[`data.sql`](../../src/backend/src/main/resources/db/data.sql) creates and updates the whole PostgreSQL database on Supabase: schema `app`, domains,
catalog tables, user tables, indexes, triggers, row level security, sharing views, the two backend
roles, the profile-photo bucket and the fixed catalog data (currencies, account types, transaction
types, payment methods, notification types, home cards, 260 icon keys and the 85 default categories).

The script is idempotent: it can run again at any time. It creates what is missing, replaces
functions, triggers, views and policies, refreshes the catalogs and never deletes user data. Changing
the type of an existing column or dropping a column still needs an explicit migration.

## Run it

The CI runs it on `master`, after the tests and before Render deploys the server (ADR-0042). It needs two
secrets, added once in GitHub, in Settings → Secrets and variables → Actions → New repository secret:

| Secret | Value |
|---|---|
| `SUPABASE_DB_URL` | Supabase → Connect → Session pooler: the string as it is shown, without writing the password in it |
| `SUPABASE_DB_PASSWORD` | The password of the database. If nobody has it, Supabase → Database Settings → Reset database password: the server does not use it |

When the check fails in the step "Update the database", nothing changed and the previous server goes on. Its log says
what is missing, or the line of `data.sql` and the PostgreSQL code of the error, without the text of the error because
the log is public. After correcting it, run the check again in GitHub and, if Render does not deploy by itself, deploy
the last commit from its dashboard.

By hand, for a new project:

1. Supabase dashboard → SQL editor → paste `data.sql` → Run. Or, with the same two values as variables:
   `scripts/update-database.sh`.
2. The first time only, give the two roles a password (never stored in the repository):

   ```sql
   alter role yfa_backend with password '<strong password>';
   alter role yfa_system  with password '<another strong password>';
   ```

3. Check in the Supabase dashboard, Project Settings → Data API: `app` must not be in "Exposed schemas"
   (the default list is `public` and `graphql_public`). The script also takes every privilege on `app`
   away from `PUBLIC`, `anon`, `authenticated` and `service_role` on each run, so a schema exposed by
   mistake returns nothing; the test `DataApiAccessIT` proves it.

## Who may call the functions

Every function of `app` that runs with the owner's rights (`security definer`) has a fixed, empty
`search_path`. No function is executable by `PUBLIC` or the Data API roles. The social functions
(`is_blocked_between`, `is_friend`, `public_user`, `related_user`, `search_users`, `username_of`) are
executable by `yfa_backend` only; the scheduled jobs (`yfa_system`) never call them.

## How the backend uses it

| Role | Used for | Rows visible |
|---|---|---|
| `yfa_backend` | every request on behalf of a signed-in user | that user's rows, plus the lists and groups the user takes part in |
| `yfa_system` | scheduled jobs and cross-user steps (notifying other users, debts from accepted splits) | all rows |

In every transaction of `yfa_backend`, the backend first sets the user:

```sql
select set_config('app.user_id', :userId, true);   -- true = only for this transaction
```

Before that, it resolves the Firebase user with `app.user_id_for_firebase_uid(:firebaseUid)`.
Registration sets `app.user_id` to the new id, inserts `app.app_user` and calls
`app.seed_user_defaults(:userId)`. "Delete all data" is `app.delete_own_data()`: it deletes the current
user's rows (deleted ones too, transactions included, which then leave tombstones) except the profile,
devices, currencies, home cards and notification preferences, deletes the groups and shopping lists the
user owns, and calls `app.seed_default_categories` again. "Delete profile" is `app.delete_own_profile()`:
it deletes the `app.app_user` row, which cascades to everything the user owns, and returns the Firebase
uid so the backend deletes that identity too.

Foreign keys that protect data in use (an account with transactions, a tag on a transaction…) are
checked at commit, so violations surface when the transaction commits.

## Change feed

Every synced table has `version` (from the sequence `app.change_seq`) and `updated_at`, stamped by a
trigger. Changing a child row (tags of a transaction, members of a list…) bumps its parent. Deleted rows
leave a row in `app.tombstone`. A device asks for rows and tombstones with `version > cursor`.

The read policies of the tables that grow the most (`account`, `account_entry`, `transaction`, `planned_payment`,
`occurrence`) compare each row with lists worked out once per query (`app.my_accounts`, `app.my_things`,
`app.my_group_accounts`, `app.my_shared_plans`) instead of calling a function for each row, so the first download of a
device does not slow down with everybody else's rows.

## Tests

The rules were checked against PostgreSQL 16 with stand-ins for Supabase's roles and storage schema:
two runs in a row, user isolation, sharing by list and group, the transaction rules, caps, the change
feed and profile deletion. Automated tests go into the backend's integration tests (ADR-0017).
