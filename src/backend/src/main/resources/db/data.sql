-- =============================================================================
-- YourFinanceApp — database schema for Supabase (PostgreSQL 15 or later)
--
-- Run as the `postgres` user (Supabase SQL editor or psql). The script is idempotent: running it again
-- creates only what is missing, replaces functions, triggers, views and policies, and refreshes the
-- fixed catalogs. It never deletes user data; it drops only tables that a decision retired (DEC-108:
-- username_lookup).
--
-- Design (docs/03-technical: ADR-0002, ADR-0003, ADR-0008, ADR-0009, ADR-0020, data-model.md):
--   * Everything lives in the schema `app`, which is not exposed by Supabase's Data API.
--   * The backend connects as `yfa_backend` and sets `app.user_id` in every transaction:
--         select set_config('app.user_id', '<uuid>', true);
--     Row level security then limits it to that user's rows and to the lists and groups the user belongs to.
--   * Scheduled jobs and cross-user steps (notifying other users, creating debts from accepted splits)
--     connect as `yfa_system`, whose policies allow every row.
--   * Money is stored as integer minor units (cents) in BIGINT columns ending in `_minor`.
--   * Every synced table has `version`, taken from one global sequence on each insert or update; deleted
--     rows leave a tombstone. Devices download changes with `version > cursor` (change feed).
--   * Rows of one user reference each other through composite keys (user_id, id), so a row can never
--     point at another user's account, category, tag or counterparty.
--   * Business workflows (latest-transaction rule, balances, sync) stay in the backend; the database
--     guards formats, ownership and invariants that must never break.
-- =============================================================================

begin;
-- Each change of stored rows is checked at once: with checks left for the end, PostgreSQL refuses to alter that table later on.
set constraints all immediate;
set local client_min_messages = warning;

-- -----------------------------------------------------------------------------
-- 1. Schemas and extensions
-- -----------------------------------------------------------------------------
create schema if not exists extensions;
create extension if not exists unaccent with schema extensions;
create schema if not exists app;
comment on schema app is 'YourFinanceApp data. Not exposed through the Supabase Data API; used only by the backend.';

-- -----------------------------------------------------------------------------
-- 2. Roles (passwords are set outside this script)
-- -----------------------------------------------------------------------------
do $$
begin
  if not exists (select 1 from pg_roles where rolname = 'yfa_backend') then
    create role yfa_backend login noinherit;
  end if;
  if not exists (select 1 from pg_roles where rolname = 'yfa_system') then
    create role yfa_system login noinherit;
  end if;
end $$;

comment on role yfa_backend is 'Backend requests on behalf of one user; limited by row level security to app.user_id.';
comment on role yfa_system is 'Scheduled jobs and cross-user steps of the backend; sees every row.';

-- -----------------------------------------------------------------------------
-- 3. Domains (value formats shared by many tables)
-- -----------------------------------------------------------------------------
-- Creates a domain if missing and (re)defines its check constraint, so formats can evolve in one place.
create or replace function app.ensure_domain(p_name text, p_type text, p_check text)
returns void
language plpgsql
set search_path = ''
as $$
begin
  if not exists (
    select 1 from pg_type t join pg_namespace n on n.oid = t.typnamespace
    where n.nspname = 'app' and t.typname = p_name
  ) then
    execute format('create domain app.%I as %s', p_name, p_type);
  end if;
  execute format('alter domain app.%I drop constraint if exists %I', p_name, p_name || '_check');
  execute format('alter domain app.%I add constraint %I check (%s)', p_name, p_name || '_check', p_check);
end $$;

-- DEC-206 repair: a first version made planned_payment.reminders an array of the domain "reminder", which
-- then blocks redefining that domain; it becomes text[] before the domains are checked.
do $$
begin
  if exists (select 1 from information_schema.columns where table_schema = 'app' and table_name = 'planned_payment'
             and column_name = 'reminders' and udt_name <> '_text') then
    alter table app.planned_payment alter column reminders type text[] using reminders::text[];
  end if;
end $$;

do $domains$
begin
  -- Text
  perform app.ensure_domain('name_30',        'varchar(30)',  'char_length(value) between 1 and 30 and value = btrim(value)');
  perform app.ensure_domain('name_50',        'varchar(50)',  'char_length(value) between 1 and 50 and value = btrim(value)');
  perform app.ensure_domain('note_500',       'varchar(500)', 'char_length(value) <= 500 and value = btrim(value)');
  perform app.ensure_domain('email_address',  'varchar(254)', $c$value ~* '^[^@\s]+@[^@\s]+\.[^@\s]+$'$c$);
  perform app.ensure_domain('username',       'varchar(30)',  $c$value ~ '^[a-z0-9._]{3,30}$'$c$);
  perform app.ensure_domain('country_code',   'char(2)',      $c$value ~ '^[A-Z]{2}$'$c$);
  perform app.ensure_domain('currency_code',  'char(3)',      $c$value ~ '^[A-Z]{3}$'$c$);
  perform app.ensure_domain('hex_color',      'char(7)',      $c$value ~ '^#[0-9A-Fa-f]{6}$'$c$);
  perform app.ensure_domain('icon_key',       'varchar(60)',  $c$value ~ '^[a-z][a-z0-9_]{0,59}$'$c$);
  perform app.ensure_domain('code',           'varchar(40)',  $c$value ~ '^[a-z][a-z0-9_]{0,39}$'$c$);
  perform app.ensure_domain('time_zone_name', 'varchar(64)',  'char_length(value) between 1 and 64');
  -- Money (two decimals in every currency: integer cents; one amount at most 999,999,999.99)
  perform app.ensure_domain('amount_minor',   'bigint',       'value between 1 and 99999999999');
  perform app.ensure_domain('amount0_minor',  'bigint',       'value between 0 and 99999999999');
  perform app.ensure_domain('balance_minor',  'bigint',       'value between -999999999999999 and 999999999999999');
  perform app.ensure_domain('fx_rate',        'numeric(24,12)', 'value > 0');
  -- DEC-275: with the four decimals banks publish.
  perform app.ensure_domain('percent_rate',   'numeric(7,4)', 'value between 0 and 100');
  -- Small closed sets
  perform app.ensure_domain('month_day',        'smallint', 'value between 1 and 31');
  perform app.ensure_domain('language',         'text', $c$value in ('en', 'es')$c$);
  perform app.ensure_domain('theme',            'text', $c$value in ('neutral', 'feminine')$c$);
  perform app.ensure_domain('appearance_mode',  'text', $c$value in ('light', 'dark', 'automatic')$c$);
  perform app.ensure_domain('dark_icon_colors', 'text', $c$value in ('rose_honey', 'lilac_heaven', 'orchid_lavender')$c$);
  perform app.ensure_domain('number_format',    'text', $c$value in ('comma_dot', 'dot_comma')$c$);
  perform app.ensure_domain('rate_type',        'text', $c$value in ('ea', 'mv', 'namv')$c$);
  perform app.ensure_domain('category_type',    'text', $c$value in ('income', 'expense')$c$);
  -- BR-PLN-019: a planned payment may also be a transfer.
  perform app.ensure_domain('planned_type',     'text', $c$value in ('income', 'expense', 'transfer')$c$);
  perform app.ensure_domain('category_nature',  'text', $c$value in ('none', 'must', 'need', 'want')$c$);
  perform app.ensure_domain('transaction_origin','text', $c$value in ('manual', 'planned_payment', 'installment', 'debt', 'refund', 'cashback', 'card_cashback')$c$);
  perform app.ensure_domain('alert_kind',       'text', $c$value in ('minimum', 'maximum')$c$);
  perform app.ensure_domain('plan_method',      'text', $c$value in ('constant_principal', 'fixed_installment')$c$);
  perform app.ensure_domain('plan_status',      'text', $c$value in ('active', 'completed', 'cancelled')$c$);
  perform app.ensure_domain('debt_kind',        'text', $c$value in ('lent', 'borrowed')$c$);
  perform app.ensure_domain('debt_source',      'text', $c$value in ('person', 'bank_loan', 'credit_card')$c$);
  perform app.ensure_domain('debt_status',      'text', $c$value in ('active', 'closed')$c$);
  perform app.ensure_domain('debt_action',      'text', $c$value in ('repay', 'increase')$c$);
  perform app.ensure_domain('frequency',        'text', $c$value in ('one_time', 'recurring')$c$);
  perform app.ensure_domain('reminder',         'text', $c$value in ('none', 'same_day', 'one_day', 'three_days', 'one_week')$c$);
  perform app.ensure_domain('recurrence_unit',  'text', $c$value in ('day', 'week', 'month', 'year')$c$);
  perform app.ensure_domain('monthly_mode',     'text', $c$value in ('by_day', 'by_ordinal_weekday')$c$);
  perform app.ensure_domain('recurrence_end',   'text', $c$value in ('never', 'until_date', 'after_count')$c$);
  perform app.ensure_domain('occurrence_state', 'text', $c$value in ('pending', 'confirmed', 'skipped')$c$);
  perform app.ensure_domain('budget_period',    'text', $c$value in ('weekly', 'monthly', 'yearly', 'one_time')$c$);
  perform app.ensure_domain('card_period',      'text', $c$value in ('today', 'this_week', 'this_month', 'last_month', 'this_year', 'last_7_days', 'last_30_days', 'last_12_weeks', 'last_6_months', 'last_1_year', 'last_5_years', 'next_7_days', 'next_30_days', 'rest_of_month', 'next_month')$c$);
  perform app.ensure_domain('share_kind',       'text', $c$value in ('list', 'group', 'account', 'goal', 'shared_plan', 'challenge')$c$);
  perform app.ensure_domain('invitation_state', 'text', $c$value in ('pending', 'accepted', 'declined', 'cancelled')$c$);
  perform app.ensure_domain('group_role',       'text', $c$value in ('owner', 'member')$c$);
  perform app.ensure_domain('split_mode',       'text', $c$value in ('equal', 'amounts', 'percentages')$c$);
  perform app.ensure_domain('share_state',      'text', $c$value in ('pending', 'accepted', 'declined', 'cancelled')$c$);
  perform app.ensure_domain('command_outcome',  'text', $c$value in ('accepted', 'rejected')$c$);
end $domains$;

-- -----------------------------------------------------------------------------
-- 4. Generic helpers (one job each)
-- -----------------------------------------------------------------------------
create sequence if not exists app.change_seq as bigint;
comment on sequence app.change_seq is 'Global change-feed cursor: every insert or update of a synced row takes the next value.';

-- Lowercase, accent-free and trimmed form used for uniqueness and search (BR-ACC-001, BR-CAT-003, BR-TAG-001).
create or replace function app.normalize_key(p_text text)
returns text
language sql
immutable
parallel safe
set search_path = ''
as $$ select lower(extensions.unaccent('extensions.unaccent'::regdictionary, btrim(p_text))) $$;

-- The user the backend is acting for, set per transaction with set_config('app.user_id', ..., true).
create or replace function app.current_user_id()
returns uuid
language sql
stable
set search_path = ''
as $$ select nullif(current_setting('app.user_id', true), '')::uuid $$;

-- BEFORE INSERT OR UPDATE: stamp the row for the change feed.
create or replace function app.tg_touch_row()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.version := nextval('app.change_seq');
  new.updated_at := now();
  if tg_op = 'INSERT' and new.created_at is null then
    new.created_at := now();
  end if;
  return new;
end $$;

-- AFTER INSERT, UPDATE OR DELETE on a child table: bump its parent so devices download the new child set.
-- Arguments: parent table, parent key column, child foreign-key column.
create or replace function app.tg_touch_parent()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_parent_id uuid;
begin
  v_parent_id := (to_jsonb(coalesce(new, old)) ->> tg_argv[2])::uuid;
  execute format('update app.%I set updated_at = now() where %I = $1', tg_argv[0], tg_argv[1]) using v_parent_id;
  if tg_op = 'UPDATE' and (to_jsonb(old) ->> tg_argv[2]) is distinct from (to_jsonb(new) ->> tg_argv[2]) then
    execute format('update app.%I set updated_at = now() where %I = $1', tg_argv[0], tg_argv[1])
      using (to_jsonb(old) ->> tg_argv[2])::uuid;
  end if;
  return null;
end $$;

-- AFTER DELETE: leave a tombstone so devices remove the row.
-- Arguments: owner column (user_id or owner_id), scope ('none' or the kind of shared thing, ADR-0030), scope column.
-- A scoped tombstone reaches every member of that shared thing.
create or replace function app.tg_record_tombstone()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_old jsonb := to_jsonb(old);
begin
  insert into app.tombstone (table_name, row_id, user_id, thing_kind, thing_id, version)
  values (
    tg_table_name,
    (v_old ->> 'id')::uuid,
    (v_old ->> tg_argv[0])::uuid,
    case when tg_argv[1] <> 'none' then tg_argv[1] end,
    case when tg_argv[1] <> 'none' then (v_old ->> tg_argv[2])::uuid end,
    nextval('app.change_seq')
  );
  return null;
end $$;

-- BEFORE INSERT OR UPDATE: cap the number of rows sharing a parent (tags per transaction, accounts on the home…).
-- Arguments: foreign-key column, maximum, optional condition that both the new row and the counted rows must meet.
create or replace function app.tg_check_max_rows()
returns trigger
language plpgsql
set search_path = ''
as $$
declare
  v_count   integer;
  v_applies boolean;
  v_extra   text := coalesce(nullif(tg_argv[2], ''), 'true');
begin
  execute format('select (%s) from (select ($1::%I.%I).*) as t', v_extra, tg_table_schema, tg_table_name)
    into v_applies using new;
  if not v_applies then
    return new;
  end if;
  execute format('select count(*) from %I.%I as t where t.%I = $1 and (%s) and t is distinct from $2::%I.%I',
                 tg_table_schema, tg_table_name, tg_argv[0], v_extra, tg_table_schema, tg_table_name)
    into v_count
    using (to_jsonb(new) ->> tg_argv[0])::uuid, old;
  if v_count >= tg_argv[1]::integer then
    raise exception 'at most % rows of % per %', tg_argv[1], tg_table_name, tg_argv[0]
      using errcode = 'check_violation';
  end if;
  return new;
end $$;

-- -----------------------------------------------------------------------------
-- 5. Fixed catalogs (extended by inserting rows, never by changing code)
-- -----------------------------------------------------------------------------
create table if not exists app.currency (
  code        app.currency_code primary key,
  symbol      varchar(8)  not null,
  name_en     varchar(60) not null,
  name_es     varchar(60) not null,
  has_rates   boolean     not null default true
);
comment on table app.currency is 'Currencies the app offers (ISO 4217, BR-CUR-003); has_rates = covered by the rate provider.';

create table if not exists app.account_type (
  code            app.code primary key,
  accepts_income  boolean not null,
  accepts_expense boolean not null,
  is_debt         boolean not null,
  icon            app.icon_key not null,
  position        smallint not null
);
comment on table app.account_type is 'Account types (FR-ACC-002) and the transactions they accept (BR-TRX-003).';

create table if not exists app.transaction_type (
  code     app.code primary key,
  icon     app.icon_key not null,
  position smallint not null
);

create table if not exists app.payment_method (
  code                 app.code primary key,
  allowed_for_income   boolean not null,
  allowed_for_expense  boolean not null,
  allowed_for_transfer boolean not null,
  position             smallint not null
);
comment on table app.payment_method is 'Payment methods and the transaction types that accept them (BR-TRX-005, BR-TRX-026).';

create table if not exists app.notification_type (
  code     app.code primary key,
  icon     app.icon_key not null,
  position smallint not null
);
comment on table app.notification_type is 'Notification types (BR-NOT-001); all are on by default.';
alter table app.notification_type add column if not exists default_remind_at time;
comment on column app.notification_type.default_remind_at is 'Default time of a scheduled type (BR-NOT-005); null for event types and for scheduled types whose domain has not set one yet.';
alter table app.notification_type add column if not exists timing text not null default 'event';
comment on column app.notification_type.timing is 'BR-NOT-006: scheduled (sent at the time the user chose, in the user''s time zone) or event (sent when the fact happens, once per crossing).';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'notification_type_timing' and conrelid = 'app.notification_type'::regclass) then
    alter table app.notification_type add constraint notification_type_timing check (timing in ('scheduled', 'event'));
  end if;
end $$;

create table if not exists app.card_kind (
  code       app.code primary key,
  has_period boolean not null,
  position   smallint not null
);
comment on table app.card_kind is 'Movable dashboard cards of the home (FR-HOM, BR-HOM-004).';

create table if not exists app.icon_catalog (
  key        app.icon_key primary key,
  icon_group app.code not null,
  theme      app.code
);
comment on table app.icon_catalog is 'Icon keys bundled in the app (ADR-0021, docs/03-technical/icon-catalog.md). Each key also has a feminine resource named <key>_feminine. Reference only: user data are not tied to this table, so the app can add icons first.';

create table if not exists app.default_category (
  key        app.code primary key,
  parent_key app.code references app.default_category (key),
  type       app.category_type not null,
  nature     app.category_nature not null,
  icon       app.icon_key not null references app.icon_catalog (key),
  name_en    app.name_30 not null,
  name_es    app.name_30 not null,
  position   smallint not null
);
comment on table app.default_category is 'Default catalog copied to every new user (FR-CAT-001); names follow the language until renamed (BR-CAT-007).';

-- -----------------------------------------------------------------------------
-- 6. Users and devices
-- -----------------------------------------------------------------------------
create table if not exists app.app_user (
  id                    uuid primary key,
  firebase_uid          varchar(128) not null unique,
  first_name            app.name_50 not null,
  last_name             app.name_50 not null,
  email                 app.email_address not null,
  email_key             text generated always as (lower(email)) stored,
  username              app.username not null,
  country               app.country_code not null,
  local_currency        app.currency_code not null references app.currency (code),
  profile_icon          app.icon_key not null default 'avatar_fox',
  profile_photo_version integer check (profile_photo_version > 0),
  language              app.language not null default 'en',
  theme                 app.theme not null default 'neutral',
  appearance_mode       app.appearance_mode not null default 'automatic',
  hide_amounts          boolean not null default false,
  number_format         app.number_format not null,
  month_start_day       app.month_day not null default 1,
  email_opt_out         boolean not null default false,
  time_zone             app.time_zone_name not null default 'America/Bogota',
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  version               bigint not null default 0,
  constraint app_user_email_key_unique unique (email_key),
  constraint app_user_username_unique unique (username)
);
comment on table app.app_user is 'Profile and preferences (AUT, SET). The photo file, when present, is profile-photos/{id}.webp (ADR-0020).';

create table if not exists app.device (
  id              uuid primary key,
  user_id         uuid not null references app.app_user (id) on delete cascade,
  push_token      text,
  time_zone       app.time_zone_name not null,
  clock_offset_ms bigint not null default 0,
  last_seen_at    timestamptz not null default now(),
  created_at      timestamptz not null default now()
);
comment on table app.device is 'Devices of a user: push token (ADR-0012), time zone for reminders, clock offset (ADR-0004).';

-- DEC-108: users are found through the user search, and counterparties link friends; exact username
-- lookups and their limit are gone.
drop table if exists app.username_lookup;

-- BR-SOC-001: searches of each user, counted to allow 30 a minute. Not synced; rows older than a day are removed.
create table if not exists app.user_search (
  id          bigint generated always as identity primary key,
  user_id     uuid not null references app.app_user (id) on delete cascade,
  searched_at timestamptz not null default now()
);
comment on table app.user_search is 'User searches per user, counted to limit them to 30 a minute (BR-SOC-001, NFR-PRIV-002).';

-- BR-SOC-007: the version of the terms of use the user accepted, needed to use the chat.
alter table app.app_user add column if not exists chat_terms_version integer;
alter table app.app_user add column if not exists chat_terms_accepted_at timestamptz;
-- DEC-160: the feminine theme's "White text" option; ADR-0034: the app's sounds (on by default).
alter table app.app_user add column if not exists white_text boolean not null default false;
alter table app.app_user add column if not exists sounds_enabled boolean not null default true;
-- DEC-161: the colors of the feminine icons in dark mode, chosen in settings.
alter table app.app_user add column if not exists dark_icon_colors app.dark_icon_colors not null default 'orchid_lavender';
-- DEC-237: up to how much an expense is small for the user, in the currency they chose it in; null, the suggested limit.
alter table app.app_user add column if not exists small_expense_minor app.amount_minor;
alter table app.app_user add column if not exists small_expense_currency app.currency_code references app.currency (code);
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'app_user_small_expense' and conrelid = 'app.app_user'::regclass) then
    alter table app.app_user add constraint app_user_small_expense check ((small_expense_minor is null) = (small_expense_currency is null));
  end if;
end $$;
comment on column app.app_user.chat_terms_version is 'Version of the terms of use the user accepted (BR-SOC-007); null before accepting any.';

create table if not exists app.user_currency (
  user_id    uuid not null references app.app_user (id) on delete cascade,
  code       app.currency_code not null references app.currency (code),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  primary key (user_id, code)
);
comment on table app.user_currency is 'Currencies the user works with (CUR). Rows in use cannot be removed (BR-CUR-004, enforced by foreign keys).';

create table if not exists app.exchange_rate (
  rate_date     date not null,
  currency      app.currency_code not null references app.currency (code),
  units_per_usd app.fx_rate not null,
  source        varchar(30) not null default 'frankfurter',
  fetched_at    timestamptz not null default now(),
  primary key (rate_date, currency)
);
comment on table app.exchange_rate is 'Daily rates fetched by the backend (ADR-0005); cross rates = units_per_usd(to) / units_per_usd(from).';

-- -----------------------------------------------------------------------------
-- 7. Reference data of each user
-- -----------------------------------------------------------------------------
create table if not exists app.category (
  id          uuid primary key,
  user_id     uuid not null references app.app_user (id) on delete cascade,
  parent_id   uuid,
  type        app.category_type not null,
  name        app.name_30,
  name_key    text generated always as (app.normalize_key(name)) stored,
  default_key app.code references app.default_category (key),
  nature      app.category_nature not null default 'none',
  icon        app.icon_key not null,
  visible     boolean not null default true,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0,
  constraint category_user_id_unique unique (user_id, id),
  constraint category_parent_fk foreign key (user_id, parent_id) references app.category (user_id, id),
  constraint category_not_own_parent check (parent_id is distinct from id),
  constraint category_named check (name is not null or default_key is not null),
  constraint category_default_once unique (user_id, default_key)
);
-- BR-CAT-007 (DEC-082): a default entry never has a name of its own; names given before that rule are dropped.
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'category_default_unnamed' and conrelid = 'app.category'::regclass) then
    update app.category set name = null where default_key is not null and name is not null;
    alter table app.category add constraint category_default_unnamed check (default_key is null or name is null);
  end if;
end $$;
-- DEC-232, BR-CAT-011: a category the user created serves for income and expense at once; type is then the one it was
-- created for. A default category keeps the type of the catalog (BR-CAT-007).
alter table app.category add column if not exists both_types boolean not null default false;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'category_default_one_type' and conrelid = 'app.category'::regclass) then
    alter table app.category add constraint category_default_one_type check (default_key is null or not both_types);
  end if;
end $$;
comment on table app.category is 'Categories and subcategories of a user (CAT). A default entry has no name: it comes from app.default_category in the user''s language, and its type and nature are those of the catalog (BR-CAT-007); only its icon changes, for this user alone (BR-CAT-009).';
comment on column app.category.icon is 'Key of an icon bundled in the app (ADR-0021).';

create table if not exists app.tag (
  id         uuid primary key,
  user_id    uuid not null references app.app_user (id) on delete cascade,
  name       app.name_30 not null,
  name_key   text generated always as (app.normalize_key(name)) stored,
  color      app.hex_color not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  constraint tag_user_id_unique unique (user_id, id),
  constraint tag_name_unique unique (user_id, name_key)
);
comment on column app.tag.color is 'Text on this color is derived, never stored (BR-XCT-016).';

create table if not exists app.counterparty (
  id             uuid primary key,
  user_id        uuid not null references app.app_user (id) on delete cascade,
  first_name     app.name_50 not null,
  last_name      app.name_50 not null,
  name_key       text generated always as (app.normalize_key(first_name || ' ' || last_name)) stored,
  linked_user_id uuid references app.app_user (id) on delete set null,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  version        bigint not null default 0,
  constraint counterparty_user_id_unique unique (user_id, id),
  constraint counterparty_not_self check (linked_user_id is distinct from user_id)
);

-- -----------------------------------------------------------------------------
-- 8. Accounts and ledger
-- -----------------------------------------------------------------------------
create table if not exists app.account (
  id                        uuid primary key,
  user_id                   uuid not null references app.app_user (id) on delete cascade,
  name                      app.name_30 not null,
  name_key                  text generated always as (app.normalize_key(name)) stored,
  description               app.note_500 not null,
  type                      app.code not null references app.account_type (code),
  currency                  app.currency_code not null,
  color                     app.hex_color not null,
  initial_balance_minor     app.balance_minor not null default 0,
  balance_minor             app.balance_minor not null default 0,
  excluded_from_statistics  boolean not null default false,
  min_alert_enabled         boolean not null default false,
  min_alert_threshold_minor app.amount0_minor,
  max_alert_enabled         boolean not null default false,
  max_alert_threshold_minor app.amount_minor,
  credit_limit_minor        app.amount_minor,
  interest_rate             app.percent_rate,
  rate_type                 app.rate_type,
  term_months               smallint check (term_months between 1 and 480),
  last_sequence             bigint not null default 0,
  created_at                timestamptz not null default now(),
  updated_at                timestamptz not null default now(),
  version                   bigint not null default 0,
  constraint account_user_id_unique unique (user_id, id),
  constraint account_name_unique unique (user_id, name_key),
  constraint account_currency_fk foreign key (user_id, currency) references app.user_currency (user_id, code),
  -- BR-ACC-004: balance bounds per type
  constraint account_balance_bounds check (
    case type
      when 'credit_card' then credit_limit_minor is not null and balance_minor >= -credit_limit_minor
      when 'loan'        then true
      when 'mortgage'    then true
      else balance_minor >= 0
    end),
  -- Credit card, loan and mortgage data
  constraint account_debt_fields check (
    case type
      when 'credit_card' then credit_limit_minor is not null and interest_rate is not null and rate_type is not null and term_months is null
      when 'loan'        then interest_rate is not null and rate_type is not null and term_months is not null and credit_limit_minor is null
      when 'mortgage'    then interest_rate is not null and rate_type is not null and term_months is not null and credit_limit_minor is null
      else credit_limit_minor is null and interest_rate is null and rate_type is null and term_months is null
    end),
  constraint account_min_alert check (not min_alert_enabled or min_alert_threshold_minor is not null),
  constraint account_max_alert check (not max_alert_enabled or max_alert_threshold_minor is not null)
);
-- BR-ACC-006, DEC-293: loans and mortgages have no alert. The backend turns off one sent by an earlier app instead of refusing it here.
alter table app.account drop constraint if exists account_no_min_alert_on_loans;
comment on column app.account.color is 'Text on this color is derived, never stored (BR-XCT-016).';
comment on column app.account.last_sequence is 'Highest sequence used in account_entry; the backend increments it under a row lock.';

create table if not exists app.alert_state (
  user_id    uuid not null references app.app_user (id) on delete cascade,
  account_id uuid not null,
  kind       app.alert_kind not null,
  armed      boolean not null default true,
  primary key (account_id, kind),
  constraint alert_state_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);
comment on table app.alert_state is 'Whether each balance alert may fire on the next crossing (BR-ACC-006). Server only.';

create table if not exists app.grp (
  id         uuid primary key,
  owner_id   uuid not null references app.app_user (id) on delete cascade,
  name       app.name_30 not null,
  color      app.hex_color not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0
);
comment on table app.grp is 'Sharing groups (GRP). Named grp because GROUP is reserved.';

create table if not exists app.transaction (
  id                       uuid primary key,
  user_id                  uuid not null references app.app_user (id) on delete cascade,
  type                     app.code not null references app.transaction_type (code),
  amount_minor             app.amount_minor not null,
  currency                 app.currency_code not null references app.currency (code),
  account_id               uuid,
  source_account_id        uuid,
  destination_account_id   uuid,
  destination_amount_minor app.amount_minor,
  effective_rate           app.fx_rate,
  category_id              uuid,
  note                     app.note_500,
  note_key                 text generated always as (app.normalize_key(note)) stored,
  counterparty_id          uuid,
  payment_method           app.code references app.payment_method (code),
  warranty_months          smallint check (warranty_months between 1 and 120),
  warranty_product         app.name_30,
  warranty_reminder_sent   boolean not null default false,
  gross_amount_minor       app.amount_minor,
  installments             smallint not null default 1 check (installments between 1 and 60),
  origin                   app.transaction_origin not null default 'manual',
  origin_ref               uuid,
  group_id                 uuid references app.grp (id) on delete set null,
  recorded_at              timestamptz not null,
  recorded_zone            app.time_zone_name not null,
  received_at              timestamptz,
  local_rate               app.fx_rate,
  deleted                  boolean not null default false,
  deleted_at               timestamptz,
  created_at               timestamptz not null default now(),
  updated_at               timestamptz not null default now(),
  version                  bigint not null default 0,
  constraint transaction_user_id_unique unique (user_id, id),
  constraint transaction_account_fk     foreign key (user_id, account_id)             references app.account (user_id, id),
  constraint transaction_source_fk      foreign key (user_id, source_account_id)      references app.account (user_id, id),
  constraint transaction_destination_fk foreign key (user_id, destination_account_id) references app.account (user_id, id),
  constraint transaction_category_fk    foreign key (user_id, category_id)            references app.category (user_id, id),
  constraint transaction_counterparty_fk foreign key (user_id, counterparty_id)       references app.counterparty (user_id, id) on delete set null (counterparty_id),
  -- Shape of each type (BR-TRX-004, BR-TRX-024)
  constraint transaction_shape check (
    case type
      when 'transfer' then account_id is null and category_id is null
                      and source_account_id is not null and destination_account_id is not null
                      and source_account_id <> destination_account_id
      -- BR-DBT-010: debt movements carry no category; every other income and expense needs one.
      else account_id is not null and ((origin = 'debt') = (category_id is null))
       and source_account_id is null and destination_account_id is null
       and destination_amount_minor is null and effective_rate is null
    end),
  -- BR-DBT-010: a payment method on everything but debt movements.
  constraint transaction_payment_method check ((origin = 'debt') = (payment_method is null)),
  constraint transaction_cross_currency check ((destination_amount_minor is null) = (effective_rate is null)),
  constraint transaction_warranty check ((warranty_months is null and warranty_product is null) or type = 'expense'),
  constraint transaction_gross check (gross_amount_minor is null or (type = 'income' and gross_amount_minor >= amount_minor)),
  constraint transaction_installments check (installments = 1 or type in ('expense', 'transfer')),
  constraint transaction_deleted check (deleted = (deleted_at is not null))
);
-- DEC-088 on databases created before it: payment method optional, both checks tied to origin = 'debt'.
alter table app.transaction alter column payment_method drop not null;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_payment_method' and conrelid = 'app.transaction'::regclass) then
    alter table app.transaction add constraint transaction_payment_method check ((origin = 'debt') = (payment_method is null));
  end if;
  if not exists (select 1 from pg_constraint where conname = 'transaction_shape' and conrelid = 'app.transaction'::regclass
                 and pg_get_constraintdef(oid) like '%origin%') then
    alter table app.transaction drop constraint if exists transaction_shape;
    alter table app.transaction add constraint transaction_shape check (
      case type
        when 'transfer' then account_id is null and category_id is null
                        and source_account_id is not null and destination_account_id is not null
                        and source_account_id <> destination_account_id
        else account_id is not null and ((origin = 'debt') = (category_id is null))
         and source_account_id is null and destination_account_id is null
         and destination_amount_minor is null and effective_rate is null
      end);
  end if;
end $$;
comment on table app.transaction is 'Income, expenses and transfers (TRX). Soft-deleted (BR-TRX-013); times set by the system (BR-TRX-007, BR-XCT-007).';

create table if not exists app.transaction_tag (
  user_id        uuid not null,
  transaction_id uuid not null,
  tag_id         uuid not null,
  primary key (transaction_id, tag_id),
  constraint transaction_tag_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id) on delete cascade,
  constraint transaction_tag_tag_fk foreign key (user_id, tag_id) references app.tag (user_id, id)
);

-- DEC-190: the operating costs between the gross and the net amount of an income, in the order typed.
create table if not exists app.transaction_operating_cost (
  user_id        uuid not null,
  transaction_id uuid not null,
  position       smallint not null check (position between 1 and 20),
  concept        text not null check (char_length(btrim(concept)) between 1 and 50),
  amount_minor   bigint not null check (amount_minor > 0 and amount_minor <= 99999999999),
  primary key (transaction_id, position),
  constraint transaction_operating_cost_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id) on delete cascade
);

create table if not exists app.account_entry (
  user_id             uuid not null,
  account_id          uuid not null,
  sequence            bigint not null check (sequence > 0),
  transaction_id      uuid not null,
  delta_minor         bigint not null,
  balance_after_minor app.balance_minor not null,
  recorded_at         timestamptz not null,
  deleted             boolean not null default false,
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now(),
  version             bigint not null default 0,
  primary key (account_id, sequence),
  constraint account_entry_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade,
  constraint account_entry_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id) on delete cascade
);
comment on table app.account_entry is 'One entry per account a transaction affects, in recording order. The latest transaction of an account is its highest non-deleted sequence (BR-TRX-009).';

create table if not exists app.installment_plan (
  id                    uuid primary key,
  user_id               uuid not null references app.app_user (id) on delete cascade,
  account_id            uuid not null,
  origin_transaction_id uuid,
  principal_minor       app.amount_minor not null,
  installments          smallint not null check (installments between 1 and 480),
  monthly_rate          numeric(14,12) not null check (monthly_rate >= 0),
  method                app.plan_method not null,
  start_date            date not null,
  status                app.plan_status not null default 'active',
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  version               bigint not null default 0,
  constraint installment_plan_user_id_unique unique (user_id, id),
  constraint installment_plan_account_fk foreign key (user_id, account_id) references app.account (user_id, id),
  constraint installment_plan_origin_fk foreign key (user_id, origin_transaction_id) references app.transaction (user_id, id)
);
comment on table app.installment_plan is 'Installments of card purchases, cash advances, loans and mortgages; the monthly rate stays when that of the account changes, unless the user says that it is also for what is owed (BR-ACC-015).';

-- -----------------------------------------------------------------------------
-- 9. Planned payments
-- -----------------------------------------------------------------------------
create table if not exists app.planned_payment (
  id                  uuid primary key,
  user_id             uuid not null references app.app_user (id) on delete cascade,
  type                app.planned_type not null,
  name                app.name_30 not null,
  description         app.note_500,
  category_id         uuid not null,
  account_id          uuid not null,
  amount_minor        app.amount_minor not null,
  currency            app.currency_code not null,
  payment_method      app.code not null references app.payment_method (code),
  counterparty_id     uuid,
  frequency           app.frequency not null default 'one_time',
  payment_date        date not null,
  reminder            app.reminder not null default 'none',
  rec_unit            app.recurrence_unit,
  rec_every           smallint check (rec_every between 1 and 99),
  rec_weekdays        smallint check (rec_weekdays between 1 and 127),
  rec_monthly_mode    app.monthly_mode,
  rec_month_day       app.month_day,
  rec_ordinal         smallint check (rec_ordinal between 1 and 4),
  rec_weekday         smallint check (rec_weekday between 0 and 6),
  rec_end             app.recurrence_end,
  rec_until           date,
  rec_count           smallint check (rec_count between 1 and 99),
  installment_plan_id uuid,
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now(),
  version             bigint not null default 0,
  constraint planned_payment_user_id_unique unique (user_id, id),
  constraint planned_payment_category_fk foreign key (user_id, category_id) references app.category (user_id, id),
  constraint planned_payment_account_fk foreign key (user_id, account_id) references app.account (user_id, id),
  constraint planned_payment_counterparty_fk foreign key (user_id, counterparty_id) references app.counterparty (user_id, id) on delete set null (counterparty_id),
  constraint planned_payment_currency_fk foreign key (user_id, currency) references app.user_currency (user_id, code),
  constraint planned_payment_plan_fk foreign key (user_id, installment_plan_id) references app.installment_plan (user_id, id) on delete cascade,
  -- BR-PLN-004, BR-PLN-005: a recurrence is complete and coherent
  constraint planned_payment_recurrence check (
    case frequency
      when 'one_time' then rec_unit is null and rec_every is null and rec_end is null
      else rec_unit is not null and rec_every is not null and rec_end is not null
       and (rec_unit = 'week') = (rec_weekdays is not null)
       and (rec_unit = 'month') = (rec_monthly_mode is not null)
       and (rec_monthly_mode is distinct from 'by_day' or rec_month_day is not null)
       and (rec_monthly_mode is distinct from 'by_ordinal_weekday' or (rec_ordinal is not null and rec_weekday is not null))
       and (rec_end <> 'until_date' or rec_until is not null)
       and (rec_end <> 'after_count' or rec_count is not null)
    end)
);

-- BR-PLN-014: the name of an installment plan's planned payment is automatic until the user edits it.
alter table app.planned_payment add column if not exists name_auto boolean not null default false;
comment on column app.planned_payment.name_auto is 'True while the name is written by the system (BR-PLN-014): it follows the note, the category and the language.';

create table if not exists app.planned_payment_tag (
  user_id            uuid not null,
  planned_payment_id uuid not null,
  tag_id             uuid not null,
  primary key (planned_payment_id, tag_id),
  constraint planned_payment_tag_payment_fk foreign key (user_id, planned_payment_id) references app.planned_payment (user_id, id) on delete cascade,
  constraint planned_payment_tag_tag_fk foreign key (user_id, tag_id) references app.tag (user_id, id)
);

create table if not exists app.occurrence (
  id                 uuid primary key,
  user_id            uuid not null references app.app_user (id) on delete cascade,
  planned_payment_id uuid not null,
  due_date           date not null,
  state              app.occurrence_state not null default 'pending',
  transaction_id     uuid,
  principal_minor    app.amount0_minor,
  interest_minor     app.amount0_minor,
  reminder_sent      boolean not null default false,
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now(),
  version            bigint not null default 0,
  constraint occurrence_user_id_unique unique (user_id, id),
  constraint occurrence_once_per_date unique (planned_payment_id, due_date),
  constraint occurrence_payment_fk foreign key (user_id, planned_payment_id) references app.planned_payment (user_id, id) on delete cascade,
  constraint occurrence_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id),
  constraint occurrence_confirmed check ((state = 'confirmed') = (transaction_id is not null))
);

-- DEC-272, BR-DBT-021: the insurance paid with an installment of a bank loan, an expense of its own.
alter table app.occurrence add column if not exists insurance_minor app.amount0_minor not null default 0;

-- BR-PLN-010: the rate used when the account that paid has another currency than the planned amount.
alter table app.occurrence add column if not exists effective_rate app.fx_rate;
comment on column app.occurrence.effective_rate is 'Units of the planned currency per unit of the paying account''s currency, when they differ (BR-PLN-010); for an installment, the rate of its interest expense. Set only while confirmed.';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'occurrence_rate_when_confirmed' and conrelid = 'app.occurrence'::regclass) then
    alter table app.occurrence add constraint occurrence_rate_when_confirmed check (effective_rate is null or state = 'confirmed');
  end if;
end $$;

create table if not exists app.installment (
  user_id         uuid not null,
  plan_id         uuid not null,
  number          smallint not null check (number >= 1),
  due_date        date not null,
  principal_minor app.amount0_minor not null,
  interest_minor  app.amount0_minor not null,
  occurrence_id   uuid,
  primary key (plan_id, number),
  constraint installment_plan_fk foreign key (user_id, plan_id) references app.installment_plan (user_id, id) on delete cascade,
  constraint installment_occurrence_fk foreign key (user_id, occurrence_id) references app.occurrence (user_id, id) on delete set null (occurrence_id)
);

-- -----------------------------------------------------------------------------
-- 10. Debts
-- -----------------------------------------------------------------------------
create table if not exists app.debt (
  id                    uuid primary key,
  user_id               uuid not null references app.app_user (id) on delete cascade,
  kind                  app.debt_kind not null,
  source                app.debt_source not null default 'person',
  counterparty_id       uuid,
  debt_account_id       uuid,
  account_id            uuid not null,
  currency              app.currency_code not null,
  principal_minor       app.amount_minor not null,
  outstanding_minor     bigint not null check (outstanding_minor >= 0),
  due_date              date not null,
  status                app.debt_status not null default 'active',
  origin_transaction_id uuid,
  split_share_id        uuid,
  overdue_notified      boolean not null default false,
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  version               bigint not null default 0,
  constraint debt_user_id_unique unique (user_id, id),
  constraint debt_counterparty_fk foreign key (user_id, counterparty_id) references app.counterparty (user_id, id),
  constraint debt_debt_account_fk foreign key (user_id, debt_account_id) references app.account (user_id, id),
  constraint debt_account_fk foreign key (user_id, account_id) references app.account (user_id, id),
  constraint debt_currency_fk foreign key (user_id, currency) references app.user_currency (user_id, code),
  constraint debt_origin_fk foreign key (user_id, origin_transaction_id) references app.transaction (user_id, id),
  constraint debt_source_shape check (
    case source
      when 'person' then counterparty_id is not null and debt_account_id is null
      else kind = 'borrowed' and debt_account_id is not null
    end),
  constraint debt_closed check ((status = 'closed') = (outstanding_minor = 0))
);
comment on table app.debt is 'Debts (DBT): neutral for statistics and budgets (BR-DBT-002).';

create table if not exists app.debt_record (
  id                   uuid primary key,
  user_id              uuid not null references app.app_user (id) on delete cascade,
  debt_id              uuid not null,
  action               app.debt_action not null,
  account_id           uuid not null,
  amount_minor         app.amount_minor not null,
  account_amount_minor app.amount_minor,
  transaction_id       uuid not null,
  created_at           timestamptz not null default now(),
  updated_at           timestamptz not null default now(),
  version              bigint not null default 0,
  constraint debt_record_debt_fk foreign key (user_id, debt_id) references app.debt (user_id, id) on delete cascade,
  constraint debt_record_account_fk foreign key (user_id, account_id) references app.account (user_id, id),
  constraint debt_record_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id)
);

create table if not exists app.debt_due_date_change (
  id                uuid primary key default gen_random_uuid(),
  user_id           uuid not null references app.app_user (id) on delete cascade,
  debt_id           uuid not null,
  previous_due_date date not null,
  new_due_date      date not null,
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now(),
  version           bigint not null default 0,
  constraint debt_due_date_change_debt_fk foreign key (user_id, debt_id) references app.debt (user_id, id) on delete cascade,
  constraint debt_due_date_change_later check (new_due_date > previous_due_date)
);

-- DEC-172: a bank is saved like a person (kind bank, its name in first_name and no last name); a bank loan is a
-- debt with that bank, its rate, rate type and term, and a fixed-installment plan linked to the debt. Loan and
-- mortgage accounts stay for the data that has them, but are no longer offered.
alter table app.counterparty add column if not exists kind text not null default 'person';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'counterparty_kind') then
    alter table app.counterparty add constraint counterparty_kind check (kind in ('person', 'bank'));
  end if;
  -- A bank has no last name: the column takes an empty one only for banks. Its search key is generated from
  -- it, so the key is made again around the change (its index is created again further down).
  if exists (select 1 from information_schema.columns where table_schema = 'app' and table_name = 'counterparty'
             and column_name = 'last_name' and domain_name = 'name_50') then
    alter table app.counterparty drop column name_key;
    alter table app.counterparty alter column last_name type varchar(50);
    alter table app.counterparty add column name_key text generated always as (app.normalize_key(btrim(first_name || ' ' || last_name))) stored;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'counterparty_last_name') then
    alter table app.counterparty add constraint counterparty_last_name check (
      last_name = btrim(last_name) and char_length(last_name) <= 50 and (char_length(last_name) >= 1 or kind = 'bank'));
  end if;
end $$;
-- DEC-260: a company pays, is paid, lends and borrows like a person, and like a bank has only a name.
alter table app.counterparty drop constraint if exists counterparty_kind;
alter table app.counterparty add constraint counterparty_kind check (kind in ('person', 'bank', 'company'));
-- DEC-288: the last name of a person is optional; a bank or a company has none.
alter table app.counterparty drop constraint if exists counterparty_last_name;
alter table app.counterparty add constraint counterparty_last_name check (
  last_name = btrim(last_name) and char_length(last_name) <= 50);
-- DEC-182: a person or bank created while recording, used for it, and kept out of the lists unless the user saves it.
alter table app.counterparty add column if not exists saved boolean not null default true;
alter table app.debt add column if not exists interest_rate app.percent_rate;
alter table app.debt add column if not exists rate_type app.rate_type;
alter table app.debt add column if not exists term_months smallint check (term_months between 1 and 480);
alter table app.debt drop constraint if exists debt_source_shape;
alter table app.debt add constraint debt_source_shape check (
  case source
    when 'person' then counterparty_id is not null and debt_account_id is null
    -- A bank loan is owed to a bank (DEC-172), or, in older data, tracked in a loan account.
    when 'bank_loan' then kind = 'borrowed' and (counterparty_id is not null or debt_account_id is not null)
    else kind = 'borrowed' and debt_account_id is not null
  end);
-- DEC-260: a debt with a person or a company may have no due date, its monthly interest rate, and an amount that was forgiven.
alter table app.debt alter column due_date drop not null;
alter table app.debt add column if not exists monthly_rate app.percent_rate;
alter table app.debt add column if not exists forgiven_minor bigint not null default 0 check (forgiven_minor >= 0);
-- DEC-270, BR-DBT-020: a debt owed before it was recorded: no balance changed for it and it has no movement.
alter table app.debt add column if not exists existed boolean not null default false;
comment on column app.debt.monthly_rate is 'Percentage of what is owed that each month costs, simple; null without interest (BR-DBT-018).';
comment on column app.debt.forgiven_minor is 'What whoever lent gave up; it is not in outstanding_minor (BR-DBT-019).';
alter table app.installment_plan add column if not exists debt_id uuid;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'installment_plan_debt_fk') then
    alter table app.installment_plan add constraint installment_plan_debt_fk foreign key (user_id, debt_id) references app.debt (user_id, id) on delete cascade;
  end if;
end $$;
-- DEC-173: the interest rate of a credit card's cash advances.
alter table app.account add column if not exists cash_advance_rate app.percent_rate;
-- DEC-275: the rates of a database from before had two decimals; no value changes.
do $$
declare
  c record;
begin
  for c in
    select k.table_name, k.column_name from information_schema.columns k
    join information_schema.tables t on t.table_schema = k.table_schema and t.table_name = k.table_name and t.table_type = 'BASE TABLE'
    where k.table_schema = 'app' and k.domain_schema = 'app' and k.domain_name = 'interest_rate'
  loop
    execute format('alter table app.%I alter column %I type app.percent_rate', c.table_name, c.column_name);
  end loop;
end $$;
drop domain if exists app.interest_rate;
-- DEC-268, BR-ACC-034: the days a credit card is cut and paid on, both or none.
alter table app.account add column if not exists cutoff_day smallint;
alter table app.account add column if not exists payment_day smallint;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'account_card_cycle') then
    alter table app.account add constraint account_card_cycle check (
      (cutoff_day is null and payment_day is null)
      or (type = 'credit_card' and cutoff_day between 1 and 31 and payment_day between 1 and 31 and cutoff_day is not null and payment_day is not null));
  end if;
end
$$;
-- DEC-305, BR-ACC-034: since when it has those days. A card from before has them since it was created.
alter table app.account add column if not exists cycle_since date;
comment on column app.account.cycle_since is 'No statement whose payment day was before it is late. Null without the days, or when nobody knows.';
update app.account a set cycle_since = (a.created_at at time zone u.time_zone)::date
from app.app_user u where u.id = a.user_id and a.cutoff_day is not null and a.cycle_since is null;
-- DEC-295, BR-ACC-037: how a credit card charges what is paid in installments, and the installments it remembers.
alter table app.account add column if not exists installment_method app.plan_method;
alter table app.account add column if not exists first_interest_free boolean not null default false;
alter table app.account add column if not exists advance_installments smallint;
alter table app.account add column if not exists abroad_installments smallint;
alter table app.account add column if not exists purchase_installments smallint;
alter table app.account add column if not exists interest_in_one boolean not null default false;
comment on column app.account.installment_method is 'Null until the user says it: equal installments for what is new, and what goes down since before stays (FR-ACC-034).';
comment on column app.account.first_interest_free is 'The first payment of a purchase has no interest; the second one has that of both months (BR-ACC-013).';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'account_card_charging' and conrelid = 'app.account'::regclass) then
    alter table app.account add constraint account_card_charging check (
      (type = 'credit_card' and advance_installments between 1 and 60 and abroad_installments between 1 and 60 and purchase_installments between 1 and 60)
      or (installment_method is null and not first_interest_free and advance_installments is null and abroad_installments is null
          and purchase_installments is null and not interest_in_one));
  end if;
end
$$;
-- DEC-304, BR-ACC-047: what the user said that the last closed statement of a credit card asks for, as what it has besides what was calculated.
alter table app.account add column if not exists statement_on date;
alter table app.account add column if not exists statement_more_minor bigint;
alter table app.account add column if not exists statement_late_minor bigint;
alter table app.account add column if not exists statement_only text;
comment on column app.account.statement_on is 'When the payment of that statement is due. Once another one closes, it says nothing.';
comment on column app.account.statement_more_minor is 'More interest than what was calculated, also what was already paid of it; below 0, less.';
comment on column app.account.statement_only is 'The planned payment of which it only has the interest, or all.';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'account_card_statement' and conrelid = 'app.account'::regclass) then
    alter table app.account add constraint account_card_statement check (
      (statement_on is null and statement_more_minor is null and statement_late_minor is null and statement_only is null)
      or (type = 'credit_card' and statement_on is not null and statement_more_minor is not null and statement_late_minor is not null
          and statement_late_minor >= 0 and char_length(coalesce(statement_only, '')) <= 36));
  end if;
end
$$;
-- How each plan is charged stays with it (BR-ACC-015).
alter table app.installment_plan add column if not exists first_interest_free boolean not null default false;
-- DEC-177, DEC-194: a disabled account is no longer offered for new movements; it keeps its history.
alter table app.account add column if not exists disabled boolean not null default false;
-- DEC-235: where the debit card of an account was kept before cards had a table of their own (app.card, DEC-247). Always null since then.
alter table app.account add column if not exists debit_card app.name_30;
alter table app.account drop constraint if exists account_debit_card;
alter table app.account add constraint account_debit_card check (debit_card is null or type in ('savings', 'checking', 'general'));

-- DEC-164: every limit a credit card had, from the moment the user set it (BR-STA-009). The id comes from the
-- account and the effective time (CreditLimits.changeId), so the device that made the change names it the same.
-- The rows go with their account. A credit card is never a joint account (BR-ACC-018): only its owner sees them.
create table if not exists app.credit_limit_change (
  id           uuid primary key,
  user_id      uuid references app.app_user (id) on delete set null,
  account_id   uuid not null references app.account (id) on delete cascade,
  limit_minor  app.amount_minor not null,
  effective_at timestamptz not null,
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now(),
  version      bigint not null default 0
);
comment on table app.credit_limit_change is 'Each limit of a credit card with the time it took effect (DEC-164, BR-STA-009).';
create index if not exists credit_limit_change_account_idx on app.credit_limit_change (account_id, effective_at);

-- -----------------------------------------------------------------------------
-- 11. Budgets and goals
-- -----------------------------------------------------------------------------
create table if not exists app.budget (
  id             uuid primary key,
  user_id        uuid not null references app.app_user (id) on delete cascade,
  name           app.name_30 not null,
  description    app.note_500,
  period         app.budget_period not null,
  start_date     date,
  end_date       date,
  amount_minor   app.amount_minor not null,
  currency       app.currency_code not null,
  tendency_alert boolean not null default false,
  exceeded_alert boolean not null default false,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  version        bigint not null default 0,
  constraint budget_user_id_unique unique (user_id, id),
  constraint budget_currency_fk foreign key (user_id, currency) references app.user_currency (user_id, code),
  constraint budget_dates check (
    case period
      when 'one_time' then start_date is not null and end_date is not null and start_date <= end_date
      else start_date is null and end_date is null
    end)
);

create table if not exists app.budget_category (
  user_id     uuid not null,
  budget_id   uuid not null,
  category_id uuid not null,
  primary key (budget_id, category_id),
  constraint budget_category_budget_fk foreign key (user_id, budget_id) references app.budget (user_id, id) on delete cascade,
  constraint budget_category_category_fk foreign key (user_id, category_id) references app.category (user_id, id) on delete cascade
);

create table if not exists app.budget_account (
  user_id    uuid not null,
  budget_id  uuid not null,
  account_id uuid not null,
  primary key (budget_id, account_id),
  constraint budget_account_budget_fk foreign key (user_id, budget_id) references app.budget (user_id, id) on delete cascade,
  constraint budget_account_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);

create table if not exists app.budget_tag (
  user_id   uuid not null,
  budget_id uuid not null,
  tag_id    uuid not null,
  primary key (budget_id, tag_id),
  constraint budget_tag_budget_fk foreign key (user_id, budget_id) references app.budget (user_id, id) on delete cascade,
  constraint budget_tag_tag_fk foreign key (user_id, tag_id) references app.tag (user_id, id) on delete cascade
);

create table if not exists app.budget_period_state (
  user_id        uuid not null,
  budget_id      uuid not null,
  period_start   date not null,
  tendency_fired boolean not null default false,
  exceeded_fired boolean not null default false,
  primary key (budget_id, period_start),
  constraint budget_period_state_budget_fk foreign key (user_id, budget_id) references app.budget (user_id, id) on delete cascade
);
comment on table app.budget_period_state is 'Alerts already sent in a budget period (BR-BUD-008). Server only.';

create table if not exists app.goal (
  id                 uuid primary key,
  user_id            uuid not null references app.app_user (id) on delete cascade,
  name               app.name_30 not null,
  description        app.note_500,
  target_minor       app.amount_minor not null,
  currency           app.currency_code not null,
  manual_saved_minor app.amount0_minor not null default 0,
  desired_date       date not null,
  color              app.hex_color not null,
  icon               app.icon_key not null,
  reached_notified   boolean not null default false,
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now(),
  version            bigint not null default 0,
  constraint goal_user_id_unique unique (user_id, id),
  constraint goal_currency_fk foreign key (user_id, currency) references app.user_currency (user_id, code)
);

create table if not exists app.goal_account (
  user_id    uuid not null,
  goal_id    uuid not null,
  account_id uuid not null,
  primary key (goal_id, account_id),
  constraint goal_account_one_goal unique (account_id),
  constraint goal_account_goal_fk foreign key (user_id, goal_id) references app.goal (user_id, id) on delete cascade,
  constraint goal_account_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);
comment on table app.goal_account is 'Savings and general accounts linked to a goal; each account in at most one goal (BR-GOL-002).';

-- DEC-210: savings challenges between friends, shared through memberships (ADR-0030, kind challenge).
create table if not exists app.challenge (
  id         uuid primary key,
  owner_id   uuid not null references app.app_user (id) on delete cascade,
  name       app.name_30 not null,
  ends_on    date not null,
  closed_at  timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0
);
comment on table app.challenge is 'Savings challenges (FR-GOL-009); closed_at is set on the end date and freezes the standings (BR-GOL-008).';

-- Each person takes part with one of their goals; the others see only the percentage (BR-GOL-008). The goal
-- has no foreign key: deleting it leaves an open challenge (BR-GOL-007) and keeps the result of a closed one.
create table if not exists app.challenge_entry (
  id           uuid primary key default gen_random_uuid(),
  challenge_id uuid not null references app.challenge (id) on delete cascade,
  user_id      uuid not null references app.app_user (id) on delete cascade,
  goal_id      uuid not null,
  percent      smallint not null default 0 check (percent between 0 and 100),
  place        smallint check (place >= 1),
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now(),
  version      bigint not null default 0,
  constraint challenge_entry_once unique (challenge_id, user_id)
);
comment on table app.challenge_entry is 'Who takes part in a challenge, with which goal and the percentage reached; place once closed (BR-GOL-008).';
-- DEC-242: the part of the goal already saved on joining; the percentage counts only what is saved after it. The
-- people of a challenge from before keep 0: their percentage is still that of the whole goal.
alter table app.challenge_entry add column if not exists start_share numeric(14, 12) not null default 0;
alter table app.challenge_entry drop constraint if exists challenge_entry_start_share;
alter table app.challenge_entry add constraint challenge_entry_start_share check (start_share between 0 and 1);
create index if not exists challenge_entry_goal_idx on app.challenge_entry (goal_id);

-- -----------------------------------------------------------------------------
-- 12. Home, notifications and sync support
-- -----------------------------------------------------------------------------
create table if not exists app.home_card (
  user_id    uuid not null references app.app_user (id) on delete cascade,
  kind       app.code not null references app.card_kind (code),
  position   smallint not null check (position >= 1),
  created_at timestamptz not null default now(),
  primary key (user_id, kind),
  constraint home_card_position_unique unique (user_id, position) deferrable initially deferred
);
comment on table app.home_card is 'Movable cards of the home, each at most once (BR-HOM-004). The gauges and accounts cards are fixed and not stored.';

-- FR-HOM-012, FR-STA-023, DEC-153: one period per user and card, the same on the home and in statistics,
-- kept when the card leaves the home. A card without a row shows its default period.
create table if not exists app.card_setting (
  user_id    uuid not null references app.app_user (id) on delete cascade,
  kind       app.code not null references app.card_kind (code),
  period     app.card_period not null,
  created_at timestamptz not null default now(),
  primary key (user_id, kind)
);
comment on table app.card_setting is 'Period chosen for each dashboard card, on the home and in statistics (FR-HOM-012, FR-STA-023, DEC-153).';

-- The period used to live on the home card (before DEC-153): copied once to card_setting, then dropped.
do $$
begin
  if exists (select 1 from information_schema.columns where table_schema = 'app' and table_name = 'home_card' and column_name = 'period') then
    insert into app.card_setting (user_id, kind, period)
    select user_id, kind, period from app.home_card where period is not null and period <> 'this_month'
    on conflict do nothing;
    -- Deferred checks of the rows just copied run now, so later steps can alter card_setting.
    set constraints all immediate;
    alter table app.home_card drop column period;
  end if;
end $$;

create table if not exists app.home_account (
  user_id    uuid not null,
  account_id uuid not null,
  position   smallint not null check (position between 1 and 3),
  primary key (user_id, account_id),
  constraint home_account_position_unique unique (user_id, position) deferrable initially deferred,
  constraint home_account_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);

create table if not exists app.notification (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid not null references app.app_user (id) on delete cascade,
  type        app.code not null references app.notification_type (code),
  title       varchar(120) not null,
  body        varchar(500) not null,
  target_type app.code,
  target_id   uuid,
  read        boolean not null default false,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0
);
comment on table app.notification is 'Inbox (NOT), written in the user''s language by the backend.';
alter table app.notification add column if not exists dedupe_key text;
comment on column app.notification.dedupe_key is 'What the notification tells: type, item and its day, or the change of the user that caused it. The id comes from it, so the server and the phones write the same one (BR-NOT-010).';
alter table app.notification add column if not exists cleared boolean not null default false;
comment on column app.notification.cleared is 'DEC-212: left the inbox when the user cleared the history. The row stays, so its dedupe key keeps it from being sent again.';

create table if not exists app.notification_preference (
  user_id uuid not null references app.app_user (id) on delete cascade,
  type    app.code not null references app.notification_type (code),
  enabled boolean not null default true,
  primary key (user_id, type)
);
alter table app.notification_preference add column if not exists remind_at time;
-- DEC-204: for warranties, the days before expiry of each reminder: one to three, each equal to or fewer
-- than the one before; null is the default, 30 days.
alter table app.notification_preference add column if not exists remind_days smallint[];
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'notification_preference_remind_days' and conrelid = 'app.notification_preference'::regclass) then
    alter table app.notification_preference add constraint notification_preference_remind_days
      check (remind_days is null or (cardinality(remind_days) between 1 and 3 and 1 <= all (remind_days) and 365 >= all (remind_days)));
  end if;
end $$;
comment on column app.notification_preference.remind_at is 'Time the user chose for a scheduled type, to the minute, in the user''s time zone (BR-NOT-005); null for event types (BR-NOT-006).';
do $$
begin
  -- BR-NOT-005: times were on the hour until DEC-311, and in steps of 15 minutes before that. Now any minute is a time.
  if exists (select 1 from pg_constraint where conname = 'notification_preference_remind_step' and conrelid = 'app.notification_preference'::regclass
             and pg_get_constraintdef(oid) ilike '%minute%') then
    alter table app.notification_preference drop constraint notification_preference_remind_step;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'notification_preference_remind_step' and conrelid = 'app.notification_preference'::regclass) then
    alter table app.notification_preference add constraint notification_preference_remind_step check (remind_at is null or extract(second from remind_at) = 0);
  end if;
end $$;

-- BR-NOT-006: only scheduled types have a time. A check cannot read the type, so a trigger does.
create or replace function app.tg_notification_preference_timing() returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.remind_at is not null and (select timing from app.notification_type where code = new.type) <> 'scheduled' then
    raise exception 'BR-NOT-006: only scheduled notification types have a time (%)', new.type using errcode = '23514';
  end if;
  return new;
end $$;
drop trigger if exists notification_preference_timing on app.notification_preference;
create trigger notification_preference_timing before insert or update of type, remind_at on app.notification_preference
  for each row execute function app.tg_notification_preference_timing();

create table if not exists app.command_log (
  command_id  uuid primary key,
  user_id     uuid not null references app.app_user (id) on delete cascade,
  device_id   uuid,
  type        app.code not null,
  received_at timestamptz not null default now(),
  outcome     app.command_outcome not null,
  reason      varchar(200)
);
comment on table app.command_log is 'Processed upload commands; makes retries idempotent (ADR-0002). Purged after 90 days.';

-- ADR-0043: until when each job of the backend did its work, so after a restart it goes on from there.
create table if not exists app.job_run (
  job        app.code primary key,
  done_until timestamptz not null
);
comment on table app.job_run is 'Until when each scheduled job of the backend did its work (ADR-0043). Only yfa_system uses it.';

create table if not exists app.tombstone (
  version    bigint primary key,
  table_name varchar(63) not null,
  row_id     uuid not null,
  user_id    uuid,
  thing_kind app.code,
  thing_id   uuid,
  deleted_at timestamptz not null default now()
);
comment on table app.tombstone is 'Rows physically deleted, so devices remove them through the change feed. Purged after 90 days.';
-- ADR-0030: the scope of a tombstone is any shared thing; it replaces the list and group columns.
alter table app.tombstone add column if not exists thing_kind app.code;
alter table app.tombstone add column if not exists thing_id uuid;
do $$
begin
  if exists (select 1 from information_schema.columns where table_schema = 'app' and table_name = 'tombstone' and column_name = 'list_id') then
    update app.tombstone set thing_kind = 'list', thing_id = list_id where list_id is not null;
    update app.tombstone set thing_kind = 'group', thing_id = group_id where group_id is not null;
    -- Its read policy goes with the columns and is created again in section 19.
    alter table app.tombstone drop column list_id cascade, drop column group_id cascade;
  end if;
end $$;

-- -----------------------------------------------------------------------------
-- 13. Shopping lists (shared with friends through memberships, section 14b)
-- -----------------------------------------------------------------------------
create table if not exists app.shopping_list (
  id          uuid primary key,
  owner_id    uuid not null references app.app_user (id) on delete cascade,
  name        app.name_30 not null,
  description app.note_500,
  currency    app.currency_code not null references app.currency (code),
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0
);
-- DEC-203: an optional icon of the list, one of the icons bundled in the app.
alter table app.shopping_list add column if not exists icon app.icon_key references app.icon_catalog (key);

create table if not exists app.shopping_item (
  id          uuid primary key,
  list_id     uuid not null references app.shopping_list (id) on delete cascade,
  name        app.name_50 not null,
  price_minor app.amount0_minor not null,
  bought      boolean not null default false,
  created_by  uuid references app.app_user (id) on delete set null,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0
);

-- DEC-267: how many of an item (BR-SHP-007), and whether its purchase was recorded as an expense (BR-SHP-008).
alter table app.shopping_item add column if not exists quantity smallint not null default 1 constraint shopping_item_quantity check (quantity between 1 and 999);
alter table app.shopping_item add column if not exists recorded boolean not null default false constraint shopping_item_recorded check (bought or not recorded);

-- -----------------------------------------------------------------------------
-- 14. Group sharing
-- -----------------------------------------------------------------------------
create table if not exists app.grp_shared_account (
  group_id   uuid not null references app.grp (id) on delete cascade,
  user_id    uuid not null,
  account_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (group_id, account_id),
  constraint grp_shared_account_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);
comment on table app.grp_shared_account is 'Accounts a member shares with a group, read-only for the others (FR-GRP-004, BR-GRP-002, BR-GRP-005); they leave with the member.';

create table if not exists app.grp_budget (
  id             uuid primary key,
  group_id       uuid not null references app.grp (id) on delete cascade,
  created_by     uuid references app.app_user (id) on delete set null,
  name           app.name_30 not null,
  description    app.note_500,
  period         app.budget_period not null,
  start_date     date,
  end_date       date,
  amount_minor   app.amount_minor not null,
  currency       app.currency_code not null references app.currency (code),
  tendency_alert boolean not null default false,
  exceeded_alert boolean not null default false,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  version        bigint not null default 0,
  constraint grp_budget_dates check (
    case period
      when 'one_time' then start_date is not null and end_date is not null and start_date <= end_date
      else start_date is null and end_date is null
    end)
);
comment on table app.grp_budget is 'Group budgets: count the expenses members attach to the group (FR-GRP-005).';

create table if not exists app.grp_budget_period_state (
  budget_id      uuid not null references app.grp_budget (id) on delete cascade,
  period_start   date not null,
  tendency_fired boolean not null default false,
  exceeded_fired boolean not null default false,
  primary key (budget_id, period_start)
);

create table if not exists app.split (
  id             uuid primary key,
  user_id        uuid not null references app.app_user (id) on delete cascade,
  group_id       uuid not null references app.grp (id) on delete cascade,
  transaction_id uuid not null,
  mode           app.split_mode not null default 'equal',
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  version        bigint not null default 0,
  constraint split_once unique (transaction_id),
  constraint split_transaction_fk foreign key (user_id, transaction_id) references app.transaction (user_id, id) on delete cascade
);
comment on table app.split is 'An expense split among group members by its payer (user_id) (FR-GRP-006).';

create table if not exists app.split_share (
  id           uuid primary key,
  split_id     uuid not null references app.split (id) on delete cascade,
  user_id      uuid not null references app.app_user (id) on delete cascade,
  amount_minor app.amount_minor not null,
  state        app.share_state not null default 'pending',
  decided_at   timestamptz,
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now(),
  version      bigint not null default 0,
  constraint split_share_member_once unique (split_id, user_id),
  constraint split_share_decided check ((state = 'pending') = (decided_at is null))
);
comment on table app.split_share is 'Share of each member; the shares add up to the expense (BR-GRP-003, checked at commit). Cancelled when the member leaves the group before answering (DEC-139).';

do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'debt_split_share_fk') then
    alter table app.debt add constraint debt_split_share_fk
      foreign key (split_share_id) references app.split_share (id) on delete set null;
  end if;
end $$;

create table if not exists app.grp_activity (
  id         uuid primary key default gen_random_uuid(),
  group_id   uuid not null references app.grp (id) on delete cascade,
  actor_id   uuid references app.app_user (id) on delete set null,
  kind       app.code not null,
  target_id  uuid,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0
);
comment on table app.grp_activity is 'Group feed: shared transactions, budget alerts, split requests and repayments (FR-GRP-007).';

-- -----------------------------------------------------------------------------
-- 14a. Social: friends, blocks and reports (SOC, DEC-108, DEC-109)
-- -----------------------------------------------------------------------------
create table if not exists app.friend_request (
  id          uuid primary key,
  sender_id   uuid not null references app.app_user (id) on delete cascade,
  receiver_id uuid not null references app.app_user (id) on delete cascade,
  state       text not null default 'pending',
  created_at  timestamptz not null default now(),
  answered_at timestamptz,
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0,
  constraint friend_request_state check (state in ('pending', 'accepted', 'declined', 'cancelled')),
  constraint friend_request_not_self check (sender_id <> receiver_id)
);
comment on table app.friend_request is 'Friend requests (BR-SOC-003): at most one pending between two users. The sender never sees that a request was declined.';

-- Two friends, the lower id first, so a pair has one row.
create table if not exists app.friendship (
  id         uuid primary key,
  user_low   uuid not null references app.app_user (id) on delete cascade,
  user_high  uuid not null references app.app_user (id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  constraint friendship_order check (user_low < user_high),
  constraint friendship_pair unique (user_low, user_high)
);
comment on table app.friendship is 'Friends (FR-SOC-004): the condition to chat and to share (DEC-108).';

create table if not exists app.user_block (
  id         uuid primary key,
  blocker_id uuid not null references app.app_user (id) on delete cascade,
  blocked_id uuid not null references app.app_user (id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  constraint user_block_not_self check (blocker_id <> blocked_id),
  constraint user_block_pair unique (blocker_id, blocked_id)
);
comment on table app.user_block is 'Blocks (BR-SOC-005); only the blocker sees them.';

-- Reports stay after either user deletes their profile, for the product owner's review.
create table if not exists app.user_report (
  id                uuid primary key,
  reporter_id       uuid references app.app_user (id) on delete set null,
  reported_user_id  uuid references app.app_user (id) on delete set null,
  reported_username text not null,
  message_id        uuid,
  reported_text     text,
  reason            text not null,
  text              varchar(500),
  created_at        timestamptz not null default now(),
  reviewed_at       timestamptz,
  review_note       text,
  constraint user_report_reason check (reason in ('spam', 'harassment', 'sexual_or_violent', 'impersonation', 'other'))
);
comment on table app.user_report is 'Reports of users and messages (BR-SOC-006), reviewed by the product owner in Supabase (DEC-109). reported_text keeps a message as it was when reported.';

-- -----------------------------------------------------------------------------
-- 14b. Generic sharing: memberships and invitations (SHR, ADR-0030)
-- -----------------------------------------------------------------------------
-- One table of members and one of invitations for every kind of shared thing. A shared thing is a row
-- of the table its kind names (app.share_table); its owner column and its owner membership move together.
create table if not exists app.membership (
  id         uuid primary key default gen_random_uuid(),
  kind       app.share_kind not null,
  thing_id   uuid not null,
  user_id    uuid not null references app.app_user (id) on delete cascade,
  role       app.group_role not null default 'member',
  joined_at  timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  constraint membership_once unique (kind, thing_id, user_id)
);
comment on table app.membership is 'Owner and members of every shared thing (BR-SHR-001); joined_at orders the succession (BR-SHR-004).';

create table if not exists app.invitation (
  id          uuid primary key,
  kind        app.share_kind not null,
  thing_id    uuid not null,
  inviter_id  uuid not null references app.app_user (id) on delete cascade,
  invitee_id  uuid not null references app.app_user (id) on delete cascade,
  state       app.invitation_state not null default 'pending',
  created_at  timestamptz not null default now(),
  answered_at timestamptz,
  updated_at  timestamptz not null default now(),
  version     bigint not null default 0,
  constraint invitation_answered check ((state = 'pending') = (answered_at is null)),
  constraint invitation_not_self check (inviter_id <> invitee_id)
);
comment on table app.invitation is 'Invitations of friends to shared things (FR-SHR-001, FR-SHR-002); only a pending one changes, once.';

-- DEC-120: list_member and grp_member move into the tables above, once; their data is test data.
do $$
begin
  -- Read the old member tables; section 20 creates it again.
  drop view if exists app.user_directory;
  if to_regclass('app.list_member') is not null then
    insert into app.invitation (id, kind, thing_id, inviter_id, invitee_id, state, created_at)
    select gen_random_uuid(), 'list', m.list_id, l.owner_id, m.user_id, 'pending', m.invited_at
    from app.list_member m join app.shopping_list l on l.id = m.list_id
    where m.state = 'invited' and m.user_id <> l.owner_id;
    insert into app.membership (kind, thing_id, user_id, role, joined_at)
    select 'list', m.list_id, m.user_id, 'member', m.joined_at from app.list_member m where m.state = 'member'
    on conflict (kind, thing_id, user_id) do nothing;
    drop table app.list_member;
  end if;
  if to_regclass('app.grp_member') is not null then
    alter table app.grp_shared_account drop constraint if exists grp_shared_account_member_fk;
    insert into app.invitation (id, kind, thing_id, inviter_id, invitee_id, state, created_at)
    select gen_random_uuid(), 'group', m.group_id, g.owner_id, m.user_id, 'pending', m.invited_at
    from app.grp_member m join app.grp g on g.id = m.group_id
    where m.state = 'invited' and m.user_id <> g.owner_id;
    insert into app.membership (kind, thing_id, user_id, role, joined_at)
    select 'group', m.group_id, m.user_id, m.role, m.joined_at from app.grp_member m where m.state = 'member'
    on conflict (kind, thing_id, user_id) do nothing;
    drop table app.grp_member;
  end if;
  drop domain if exists app.membership_state;
end $$;

-- Every list and group has its owner as a membership with role owner. Only the missing rows: the limit
-- checks of membership run before a conflict is detected, so a run again must not try existing rows.
insert into app.membership (kind, thing_id, user_id, role, joined_at)
select 'list', l.id, l.owner_id, 'owner', l.created_at from app.shopping_list l
where not exists (select 1 from app.membership m where m.kind = 'list' and m.thing_id = l.id and m.user_id = l.owner_id)
on conflict (kind, thing_id, user_id) do nothing;
insert into app.membership (kind, thing_id, user_id, role, joined_at)
select 'group', g.id, g.owner_id, 'owner', g.created_at from app.grp g
where not exists (select 1 from app.membership m where m.kind = 'group' and m.thing_id = g.id and m.user_id = g.owner_id)
on conflict (kind, thing_id, user_id) do nothing;

-- -----------------------------------------------------------------------------
-- 14c. Joint accounts (ADR-0027, DEC-104, DEC-117) and membership chats (CHT, ADR-0028)
-- -----------------------------------------------------------------------------
-- A joint account is an ordinary account whose membership has members besides its owner. The account
-- keeps user_id as its owner. A transaction keeps user_id as the person who recorded it (their category,
-- tags and counterparty) and author_id as the author shown to the members: null is "Deleted user", and
-- then user_id is the joint account's owner, who keeps the row (BR-ACC-024).
alter table app.transaction add column if not exists author_id uuid references app.app_user (id) on delete set null;
comment on column app.transaction.author_id is 'Author shown to the members of a joint account; null after the author deleted their data or profile (BR-ACC-021, BR-ACC-024).';

-- FR-WAR-003, DEC-152: when the warranty period was set, so a warranty set after that day's reminder time
-- waits for the next one; a new period sets the reminder up again.
alter table app.transaction add column if not exists warranty_set_at timestamptz;
update app.transaction set warranty_set_at = recorded_at where warranty_months is not null and warranty_set_at is null;
-- DEC-204: the days before expiry of the last reminder sent for the warranty; null: none yet. A reminder
-- sent before DEC-204 was the one of 30 days.
alter table app.transaction add column if not exists warranty_reminded_days smallint;
update app.transaction set warranty_reminded_days = 30 where warranty_reminder_sent and warranty_reminded_days is null;

create or replace function app.tg_transaction_warranty() returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.warranty_months is null then
    new.warranty_set_at := null;
  elsif tg_op = 'INSERT' then
    new.warranty_set_at := coalesce(new.warranty_set_at, new.recorded_at);
  elsif new.warranty_months is distinct from old.warranty_months then
    new.warranty_set_at := now();
    new.warranty_reminder_sent := false;
    new.warranty_reminded_days := null;
  end if;
  return new;
end $$;
drop trigger if exists transaction_warranty on app.transaction;
create trigger transaction_warranty before insert or update of warranty_months on app.transaction
  for each row execute function app.tg_transaction_warranty();

-- Accounts are referenced by id alone where a member may use an account they do not own; a trigger
-- checks that the user owns the account or is a member of it (app.account_usable).
do $$
declare r record;
begin
  for r in
    select * from (values
      ('transaction', 'transaction_account_fk', 'account_id', 'transaction_account_ref', ''),
      ('transaction', 'transaction_source_fk', 'source_account_id', 'transaction_source_ref', ''),
      ('transaction', 'transaction_destination_fk', 'destination_account_id', 'transaction_destination_ref', ''),
      ('planned_payment', 'planned_payment_account_fk', 'account_id', 'planned_payment_account_ref', ''),
      ('budget_account', 'budget_account_account_fk', 'account_id', 'budget_account_account_ref', 'on delete cascade'),
      ('goal_account', 'goal_account_account_fk', 'account_id', 'goal_account_account_ref', 'on delete cascade'),
      ('home_account', 'home_account_account_fk', 'account_id', 'home_account_account_ref', 'on delete cascade'),
      ('alert_state', 'alert_state_account_fk', 'account_id', 'alert_state_account_ref', 'on delete cascade'),
      -- Debts recorded on an account before it was shared stay with their author when the account changes owner.
      ('debt', 'debt_account_fk', 'account_id', 'debt_account_ref', ''),
      ('debt_record', 'debt_record_account_fk', 'account_id', 'debt_record_account_ref', '')
    ) as v(table_name, old_name, column_name, new_name, action)
  loop
    execute format('alter table app.%I drop constraint if exists %I', r.table_name, r.old_name);
    if not exists (select 1 from pg_constraint where conname = r.new_name) then
      execute format('alter table app.%I add constraint %I foreign key (%I) references app.account (id) %s',
                     r.table_name, r.new_name, r.column_name, r.action);
    end if;
  end loop;
  -- An entry belongs to the account's owner and follows the account when the owner changes; the
  -- transaction it comes from may be another member's.
  alter table app.account_entry drop constraint if exists account_entry_transaction_fk;
  if not exists (select 1 from pg_constraint where conname = 'account_entry_transaction_ref') then
    alter table app.account_entry add constraint account_entry_transaction_ref
      foreign key (transaction_id) references app.transaction (id) on delete cascade;
  end if;
  if exists (select 1 from pg_constraint where conname = 'account_entry_account_fk' and confupdtype <> 'c') then
    alter table app.account_entry drop constraint account_entry_account_fk;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'account_entry_account_fk') then
    alter table app.account_entry add constraint account_entry_account_fk
      foreign key (user_id, account_id) references app.account (user_id, id) on update cascade on delete cascade;
  end if;
  -- BR-ACC-024: a transaction of a deleted author keeps amount, date and note, without category, payment
  -- method or the deleted user's own account.
  if not exists (select 1 from pg_constraint where conname = 'transaction_shape' and conrelid = 'app.transaction'::regclass
                 and pg_get_constraintdef(oid) like '%author_id%') then
    alter table app.transaction drop constraint if exists transaction_shape;
    alter table app.transaction add constraint transaction_shape check (
      case type
        when 'transfer' then account_id is null and category_id is null
                        and (source_account_id is not null or author_id is null)
                        and (destination_account_id is not null or author_id is null)
                        and coalesce(source_account_id, destination_account_id) is not null
                        and source_account_id is distinct from destination_account_id
        else account_id is not null and (((origin = 'debt') = (category_id is null)) or (author_id is null and category_id is null))
         and source_account_id is null and destination_account_id is null
         and destination_amount_minor is null and effective_rate is null
      end);
    alter table app.transaction drop constraint if exists transaction_payment_method;
    alter table app.transaction add constraint transaction_payment_method
      check (((origin = 'debt') = (payment_method is null)) or (author_id is null and payment_method is null));
  end if;
end $$;

-- DEC-247, BR-ACC-027: a card is a thing of its own. A debit card always has the savings, checking or general
-- account whose money it spends, and goes with it; a credit card has its debt, limit and rate in the account of type
-- credit_card with its same id, whose name it uses, and can have the account it is paid from.
create table if not exists app.card (
  id                uuid primary key,
  user_id           uuid not null references app.app_user (id) on delete cascade,
  kind              text not null check (kind in ('debit', 'credit')),
  name              app.name_30,
  account_id        uuid references app.account (id) on delete set null,
  credit_account_id uuid unique references app.account (id) on delete cascade,
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now(),
  version           bigint not null default 0,
  constraint card_debit_name check ((kind = 'debit') = (name is not null)),
  constraint card_debit_account check (kind = 'credit' or account_id is not null),
  constraint card_credit_account check ((kind = 'credit') = (credit_account_id is not null) and (credit_account_id is null or credit_account_id = id))
);
create index if not exists card_user_idx on app.card (user_id, version);
create index if not exists card_account_idx on app.card (account_id) where account_id is not null;

-- Every credit card account has its card, and only while it is one.
create or replace function app.tg_credit_card() returns trigger language plpgsql set search_path = ''
as $$
begin
  if new.type = 'credit_card' then
    insert into app.card (id, user_id, kind, credit_account_id) values (new.id, new.user_id, 'credit', new.id) on conflict (id) do nothing;
  elsif tg_op = 'UPDATE' then
    delete from app.card where credit_account_id = new.id;
  end if;
  return null;
end $$;
create or replace trigger credit_card after insert or update of type on app.account
  for each row execute function app.tg_credit_card();
-- The debit cards of an account go with it, also those of the other people of a joint account.
create or replace function app.tg_account_cards() returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.card where account_id = old.id and kind = 'debit';
  return old;
end $$;
create or replace trigger account_cards before delete on app.account
  for each row execute function app.tg_account_cards();
-- Whether a card of anybody is linked to an account of the current user: its type stays one that has cards.
create or replace function app.account_has_cards(p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.card c join app.account a on a.id = c.account_id
                 where a.id = p_account and a.user_id = app.current_user_id())
$$;
-- The version is given here because the trigger that numbers the rows may not exist yet; without it devices would miss them.
insert into app.card (id, user_id, kind, credit_account_id, version)
  select id, user_id, 'credit', id, nextval('app.change_seq') from app.account where type = 'credit_card' on conflict (id) do nothing;
-- The debit cards registered as a name of their account.
insert into app.card (id, user_id, kind, name, account_id, version)
  select id, user_id, 'debit', debit_card, id, nextval('app.change_seq') from app.account where debit_card is not null on conflict (id) do nothing;
update app.account set debit_card = null where debit_card is not null;

-- DEC-253, BR-ACC-032: a pocket is money of an account set aside under a name. The balance of the account still has it; the
-- server never lets the balance go below what its pockets hold. Only accounts of one person have them.
create table if not exists app.pocket (
  id           uuid primary key,
  user_id      uuid not null references app.app_user (id) on delete cascade,
  account_id   uuid not null,
  name         app.name_30 not null,
  name_key     text generated always as (app.normalize_key(name)) stored,
  color        app.hex_color not null,
  icon         app.icon_key not null,
  amount_minor app.balance_minor not null default 0,
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now(),
  version      bigint not null default 0,
  constraint pocket_user_id_unique unique (user_id, id),
  constraint pocket_name_unique unique (account_id, name_key),
  constraint pocket_not_negative check (amount_minor >= 0),
  constraint pocket_account_fk foreign key (user_id, account_id) references app.account (user_id, id) on delete cascade
);
create index if not exists pocket_user_idx on app.pocket (user_id, version);

-- FR-ACC-028: each time money was put in (positive) or taken out (negative), with what the pocket held then.
create table if not exists app.pocket_move (
  id                 uuid primary key,
  user_id            uuid not null references app.app_user (id) on delete cascade,
  pocket_id          uuid not null,
  delta_minor        bigint not null check (delta_minor <> 0),
  amount_after_minor app.balance_minor not null check (amount_after_minor >= 0),
  recorded_at        timestamptz not null,
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now(),
  version            bigint not null default 0,
  constraint pocket_move_pocket_fk foreign key (user_id, pocket_id) references app.pocket (user_id, id) on delete cascade
);
create index if not exists pocket_move_user_idx on app.pocket_move (user_id, version);
create index if not exists pocket_move_pocket_idx on app.pocket_move (pocket_id, recorded_at desc);

-- DEC-278, BR-ACC-035: the part of each new income of the account that goes to the pocket, in percent; null is none.
-- A move made by an income keeps which one and the percentage it had, so correcting or deleting the income corrects it.
alter table app.pocket add column if not exists income_percent numeric(5,2) check (income_percent > 0 and income_percent <= 100);
alter table app.pocket_move add column if not exists transaction_id uuid references app.transaction (id) on delete set null;
alter table app.pocket_move add column if not exists income_percent numeric(5,2) check (income_percent > 0 and income_percent <= 100);
create index if not exists pocket_move_transaction_idx on app.pocket_move (transaction_id) where transaction_id is not null;
comment on column app.pocket.income_percent is 'Part of each new income of the account set aside here, in percent; null when none (BR-ACC-035).';
comment on column app.pocket_move.transaction_id is 'The income that made the move; null when the user made it (BR-ACC-035).';

-- BR-GOL-009: the pockets that save for a goal; each one for one goal at most.
create table if not exists app.goal_pocket (
  user_id   uuid not null,
  goal_id   uuid not null,
  pocket_id uuid not null,
  primary key (goal_id, pocket_id),
  constraint goal_pocket_one_goal unique (pocket_id),
  constraint goal_pocket_goal_fk foreign key (user_id, goal_id) references app.goal (user_id, id) on delete cascade,
  constraint goal_pocket_pocket_fk foreign key (user_id, pocket_id) references app.pocket (user_id, id) on delete cascade
);

-- DEC-248, BR-ACC-030: the handling fee of a card is a planned payment that says so; one for each card.
alter table app.planned_payment add column if not exists card_id uuid references app.card (id) on delete cascade;
-- DEC-280, BR-TRX-028: which debit card pays, when the account has several. Without the card what was recorded stays.
alter table app.transaction add column if not exists debit_card_id uuid references app.card (id) on delete set null;
alter table app.planned_payment add column if not exists debit_card_id uuid references app.card (id) on delete set null;
create index if not exists transaction_debit_card_idx on app.transaction (debit_card_id) where debit_card_id is not null;
create index if not exists planned_payment_debit_card_idx on app.planned_payment (debit_card_id) where debit_card_id is not null;
create unique index if not exists planned_payment_card_idx on app.planned_payment (card_id) where card_id is not null;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'planned_payment_card_fee' and conrelid = 'app.planned_payment'::regclass) then
    alter table app.planned_payment add constraint planned_payment_card_fee check (
      card_id is null or (type = 'expense' and installment_plan_id is null and rec_unit is not null and rec_unit in ('month', 'year')));
  end if;
end $$;
-- Whether a fee is charged to an account of the current user: its currency stays the one of the fee (BR-ACC-030).
create or replace function app.account_has_card_fee(p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.planned_payment p join app.account a on a.id = p.account_id
                 where a.id = p_account and a.user_id = app.current_user_id() and p.card_id is not null)
$$;
-- Every transaction recorded before joint accounts has its author.
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_author_backfilled') then
    update app.transaction set author_id = user_id where author_id is null;
    -- A marker so the backfill runs once: later nulls are deleted authors.
    alter table app.transaction add constraint transaction_author_backfilled check (true);
  end if;
end $$;

-- FR-ACC-020: the balance alerts of each member who is not the owner (the owner's stay on the account).
create table if not exists app.account_member_setting (
  account_id                uuid not null references app.account (id) on delete cascade,
  user_id                   uuid not null references app.app_user (id) on delete cascade,
  min_alert_enabled         boolean not null default false,
  min_alert_threshold_minor app.amount0_minor,
  min_alert_armed           boolean not null default true,
  max_alert_enabled         boolean not null default false,
  max_alert_threshold_minor app.amount_minor,
  max_alert_armed           boolean not null default true,
  created_at                timestamptz not null default now(),
  updated_at                timestamptz not null default now(),
  version                   bigint not null default 0,
  primary key (account_id, user_id),
  constraint account_member_setting_min check (not min_alert_enabled or min_alert_threshold_minor is not null),
  constraint account_member_setting_max check (not max_alert_enabled or max_alert_threshold_minor is not null)
);
comment on table app.account_member_setting is 'Balance alerts of a joint account member who is not its owner (FR-ACC-020, BR-ACC-006, BR-ACC-007).';

-- Chats (ADR-0028). For now only the membership chat of each shared thing exists, with the events the
-- system posts (FR-CHT-003); messages written by people arrive with the chat domain.
create table if not exists app.conversation (
  id         uuid primary key,
  kind       text not null check (kind in ('direct', 'group', 'membership')),
  thing_kind app.share_kind,
  thing_id   uuid,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  version    bigint not null default 0,
  constraint conversation_membership check ((kind = 'membership') = (thing_kind is not null and thing_id is not null)),
  constraint conversation_thing_once unique (thing_kind, thing_id)
);
comment on table app.conversation is 'A chat. A membership chat belongs to one shared thing and is seen by its members (BR-CHT-004).';

create table if not exists app.chat_message (
  id              uuid primary key,
  conversation_id uuid not null references app.conversation (id) on delete cascade,
  author_id       uuid references app.app_user (id) on delete set null,
  author_name     text check (char_length(author_name) <= 101),
  kind            text not null check (kind in ('text', 'event')),
  body            text check (char_length(body) between 1 and 1000),
  event           app.code,
  amount_minor    app.amount_minor,
  currency        app.currency_code references app.currency (code),
  received_at     timestamptz not null default now(),
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now(),
  version         bigint not null default 0,
  constraint chat_message_shape check (
    case kind
      when 'text' then body is not null and event is null and amount_minor is null
      else body is null and event in ('spent', 'withdrew', 'joined', 'left') and (amount_minor is null) = (event in ('joined', 'left'))
    end),
  constraint chat_message_currency check ((amount_minor is null) = (currency is null))
);
comment on table app.chat_message is 'Messages of a chat. Events (spent, withdrew, joined, left) are posted by the system for the author named; the device writes their text in the reader''s language (FR-CHT-003, BR-ACC-019). Time and order are the server''s (BR-CHT-007).';
comment on column app.chat_message.author_name is 'First and last name of the author when the message was posted, so former members are still named; cleared with the profile (BR-CHT-006).';

-- One-to-one and free group chats (FR-CHT-001, FR-CHT-002, DEC-155). Additive while the app is tried out.
alter table app.conversation add column if not exists name text check (name is null or char_length(name) between 1 and 30);
-- A one-to-one chat is the pair of users, once: '<lower id>:<higher id>'.
alter table app.conversation add column if not exists direct_key text;
create unique index if not exists conversation_direct_key_idx on app.conversation (direct_key) where direct_key is not null;

create table if not exists app.conversation_member (
  id              uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references app.conversation (id) on delete cascade,
  user_id         uuid not null references app.app_user (id) on delete cascade,
  role            text not null default 'member' check (role in ('manager', 'member')),
  joined_at       timestamptz not null default now(),
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now(),
  version         bigint not null default 0,
  constraint conversation_member_once unique (conversation_id, user_id)
);
comment on table app.conversation_member is 'People of a one-to-one or free group chat; in a group the manager renames and removes, and joined_at orders the succession (BR-CHT-005).';
create index if not exists conversation_member_user_idx on app.conversation_member (user_id);

-- Streaks (FR-STK-001, BR-STK-001, DEC-158): the days a real opening of the app counted, with the local
-- date of the profile's time zone when the server received it. Never shown to others, only the streak.
create table if not exists app.streak_day (
  user_id     uuid not null references app.app_user (id) on delete cascade,
  day         date not null,
  recorded_at timestamptz not null default now(),
  primary key (user_id, day)
);
comment on table app.streak_day is 'Days the personal streak counted (BR-STK-001, DEC-158); computed into a streak when read (BR-STK-003).';

-- BR-CHT-007: the server orders messages; BR-CHT-003: edited and deleted marks, the text of a deleted
-- message stays hidden on the server (DEC-155).
create sequence if not exists app.chat_message_position_seq;
alter table app.chat_message add column if not exists position bigint not null default nextval('app.chat_message_position_seq');
alter table app.chat_message add column if not exists edited boolean not null default false;
alter table app.chat_message add column if not exists deleted boolean not null default false;
-- DEC-157: when it was deleted; its hidden text is erased 30 days later unless an open report names it.
alter table app.chat_message add column if not exists deleted_at timestamptz;
update app.chat_message set deleted_at = updated_at where deleted and deleted_at is null;
alter table app.chat_message drop constraint if exists chat_message_shape;
alter table app.chat_message add constraint chat_message_shape check (
  case kind
    when 'text' then (body is not null or deleted) and event is null and amount_minor is null
    else body is null and event in ('spent', 'withdrew', 'joined', 'left') and (amount_minor is null) = (event in ('joined', 'left'))
  end);
create index if not exists chat_message_conversation_position_idx on app.chat_message (conversation_id, position);
create index if not exists chat_message_author_received_idx on app.chat_message (author_id, received_at);

-- Who has a chat open on a server instance right now (ADR-0028): those get the message live, the rest a
-- push. Written by the instance holding the socket; a row older than 2 minutes without a refresh is stale.
create table if not exists app.chat_presence (
  user_id         uuid not null references app.app_user (id) on delete cascade,
  conversation_id uuid not null references app.conversation (id) on delete cascade,
  instance_id     text not null,
  seen_at         timestamptz not null default now(),
  primary key (user_id, conversation_id, instance_id)
);
comment on table app.chat_presence is 'Open chats per user and server instance (ADR-0028); the socket refreshes it every 30 seconds and it stops counting after 60 (DEC-157).';

-- -----------------------------------------------------------------------------
-- 14d. Groups (GRP, DEC-138)
-- -----------------------------------------------------------------------------
-- An account shared with a group is synced to the group's members, so it has an id and a version.
alter table app.grp_shared_account add column if not exists id uuid not null default gen_random_uuid();
alter table app.grp_shared_account add column if not exists updated_at timestamptz not null default now();
alter table app.grp_shared_account add column if not exists version bigint not null default 0;
create unique index if not exists grp_shared_account_id_idx on app.grp_shared_account (id);
-- DEC-138: a group budget's periods use its creator's month start day and time zone, fixed at creation.
alter table app.grp_budget add column if not exists month_start_day app.month_day not null default 1;
alter table app.grp_budget add column if not exists time_zone app.time_zone_name not null default 'America/Bogota';
create index if not exists grp_shared_account_account_idx on app.grp_shared_account (account_id);
create index if not exists split_share_user_idx on app.split_share (user_id);
create index if not exists debt_split_share_idx on app.debt (split_share_id) where split_share_id is not null;

-- -----------------------------------------------------------------------------
-- 14e. Linked debts (FR-DBT-010 to FR-DBT-013, DEC-113, DEC-141 to DEC-143)
-- -----------------------------------------------------------------------------
-- A lent debt offered to a friend, and once accepted, the friend's borrowed debt joined to it.
create table if not exists app.debt_link (
  id               uuid primary key,
  lender_id        uuid not null references app.app_user (id) on delete cascade,
  borrower_id      uuid not null references app.app_user (id) on delete cascade,
  lender_debt_id   uuid not null references app.debt (id) on delete cascade,
  borrower_debt_id uuid references app.debt (id) on delete set null,
  currency         app.currency_code not null references app.currency (code),
  amount_minor     app.amount_minor not null,
  due_date         date not null,
  state            text not null default 'pending' check (state in ('pending', 'accepted')),
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now(),
  version          bigint not null default 0,
  constraint debt_link_two_people check (lender_id <> borrower_id),
  constraint debt_link_accepted check ((state = 'accepted') = (borrower_debt_id is not null))
);
comment on table app.debt_link is 'A linked debt: the lender''s lent debt and, once accepted, the friend''s borrowed debt (BR-DBT-012). Seen by both.';
create unique index if not exists debt_link_lender_debt_idx on app.debt_link (lender_debt_id);
create index if not exists debt_link_borrower_idx on app.debt_link (borrower_id);

-- The shared history of a linked debt: repayments waiting for the lender, adjustments and due dates proposed.
create table if not exists app.debt_link_event (
  id                 uuid primary key,
  link_id            uuid not null references app.debt_link (id) on delete cascade,
  kind               text not null check (kind in ('repayment', 'adjustment', 'due_date')),
  author_id          uuid references app.app_user (id) on delete set null,
  amount_minor       bigint,
  due_date           date,
  state              text not null default 'pending' check (state in ('pending', 'confirmed', 'rejected', 'accepted', 'declined')),
  borrower_record_id uuid,
  created_at         timestamptz not null default now(),
  decided_at         timestamptz,
  updated_at         timestamptz not null default now(),
  version            bigint not null default 0,
  constraint debt_link_event_shape check (
    case kind
      when 'repayment' then amount_minor > 0 and due_date is null
      when 'adjustment' then amount_minor <> 0 and due_date is null
      else amount_minor is null and due_date is not null
    end)
);
comment on table app.debt_link_event is 'Repayments, adjustments and due dates of a linked debt, seen by both (BR-DBT-013, BR-DBT-014).';
create index if not exists debt_link_event_link_idx on app.debt_link_event (link_id);

-- -----------------------------------------------------------------------------
-- 14f. Shared fixed expenses (FR-PLN-009 to FR-PLN-011, DEC-114, DEC-117, DEC-125, DEC-126, DEC-144, DEC-145)
-- -----------------------------------------------------------------------------
-- The owner's planned payment charged to a joint account, split among the account's members. Each member
-- keeps what is theirs in rows of their own: the source account of their share, the category remembered for
-- paying it, and the shares they confirmed. The shares themselves are calculated, never stored.
alter table app.planned_payment add column if not exists split text;
alter table app.planned_payment add column if not exists per_person jsonb;
-- DEC-206: up to three reminders, earliest first; null keeps the single reminder of the column "reminder",
-- which also holds the earliest one for app versions that know only one.
-- A text array, not one of the domain "reminder": a domain used by an array column cannot change its check.
alter table app.planned_payment add column if not exists reminders text[];
-- DEC-311: the time of its reminders, or null to follow the time of the type (BR-NOT-005), and the moment the user set
-- them: what had already passed then is not reminded.
alter table app.planned_payment add column if not exists remind_at time;
alter table app.planned_payment add column if not exists remind_set_at timestamptz;
comment on column app.planned_payment.remind_at is 'Time of the reminders of this planned payment, to the minute, in the user''s time zone; null follows the time of planned-payment reminders (DEC-311).';
comment on column app.planned_payment.remind_set_at is 'When the user last set the date, the reminders or their time; a reminder whose moment had passed by then does not come (DEC-311).';
-- DEC-331, BR-DBT-023: what reminds of a debt before its due date: null while the user has not chosen, which is one day before, and
-- empty for none; their time, null for the one of debts; and when its date, its reminders or their time were last set.
alter table app.debt add column if not exists reminders text[];
alter table app.debt add column if not exists remind_at time;
alter table app.debt add column if not exists remind_set_at timestamptz;
comment on column app.debt.reminders is 'Reminders before the due date: null, one day before; empty, none (BR-DBT-023).';
comment on column app.debt.remind_at is 'Time of its reminders, to the minute, in the user''s time zone; null follows the time of debts (DEC-331).';
comment on column app.debt.remind_set_at is 'When its date, its reminders or their time were last set; null, when it was recorded. A reminder whose moment had passed by then does not come (BR-DBT-023).';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'debt_reminders' and conrelid = 'app.debt'::regclass) then
    alter table app.debt add constraint debt_reminders check (reminders is null or
      (cardinality(reminders) <= 3 and reminders <@ array['same_day', 'one_day', 'three_days', 'one_week']::text[]));
    alter table app.debt add constraint debt_remind_at check (remind_at is null or extract(second from remind_at) = 0);
  end if;
end $$;
-- DEC-209: an expense can be split with friends outside any group.
alter table app.split alter column group_id drop not null;
-- DEC-209: the currency of the split expense, which the people asked cannot read from the payer's transaction.
alter table app.split add column if not exists currency app.currency_code;
update app.split s set currency = t.currency from app.transaction t where t.id = s.transaction_id and s.currency is null;

-- BR-GRP-006, DEC-250: a debt can be a part of a shared expense. The debt of whoever paid says of which expense of theirs
-- it is a part, and that expense counts without it; the debt of whoever owes it counts as an expense of theirs, on the date
-- of the expense and in the category they chose. Each one keeps their own side, so neither depends on the other's data.
alter table app.debt add column if not exists shared_minor bigint;
alter table app.debt add column if not exists shared_transaction_id uuid;
alter table app.debt add column if not exists shared_at timestamptz;
alter table app.debt add column if not exists shared_category_id uuid;
-- DEC-252: the repayment recorded by the lender, for the borrower to confirm.
alter table app.debt_link_event add column if not exists lender_record_id uuid;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'debt_shared' and conrelid = 'app.debt'::regclass) then
    alter table app.debt add constraint debt_shared check (
      case when shared_minor is null then shared_transaction_id is null and shared_at is null and shared_category_id is null
           when kind = 'lent' then shared_minor >= 0 and shared_at is null and shared_category_id is null
           else shared_minor >= 0 and shared_transaction_id is null and shared_at is not null end);
    alter table app.debt add constraint debt_shared_transaction_fk foreign key (user_id, shared_transaction_id)
      references app.transaction (user_id, id) on delete set null (shared_transaction_id);
    alter table app.debt add constraint debt_shared_category_fk foreign key (user_id, shared_category_id) references app.category (user_id, id);
    -- The splits accepted before it was so.
    update app.debt d set shared_minor = d.principal_minor, shared_transaction_id = s.transaction_id
    from app.split_share sh join app.split s on s.id = sh.split_id
    where sh.id = d.split_share_id and d.kind = 'lent' and d.user_id = s.user_id and d.shared_minor is null;
    update app.debt d set shared_minor = d.principal_minor, shared_at = t.recorded_at
    from app.split_share sh join app.split s on s.id = sh.split_id join app.transaction t on t.id = s.transaction_id
    where sh.id = d.split_share_id and d.kind = 'borrowed' and d.user_id = sh.user_id and d.shared_minor is null;
  end if;
end $$;
create index if not exists debt_shared_transaction_idx on app.debt (shared_transaction_id) where shared_transaction_id is not null;
create index if not exists debt_shared_category_idx on app.debt (shared_category_id) where shared_category_id is not null;
comment on column app.debt.shared_minor is 'The part of a shared expense this debt is (BR-GRP-006); null on any other debt.';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'planned_payment_reminders' and conrelid = 'app.planned_payment'::regclass) then
    alter table app.planned_payment add constraint planned_payment_reminders check (reminders is null or
      (cardinality(reminders) <= 3 and reminders <@ array['same_day', 'one_day', 'three_days', 'one_week']::text[]));
  end if;
end $$;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'planned_payment_remind_at' and conrelid = 'app.planned_payment'::regclass) then
    alter table app.planned_payment add constraint planned_payment_remind_at check (remind_at is null or extract(second from remind_at) = 0);
  end if;
end $$;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'planned_payment_split' and conrelid = 'app.planned_payment'::regclass) then
    alter table app.planned_payment add constraint planned_payment_split check (
      (split is null and per_person is null) or (split = 'equal' and per_person is null)
      or (split = 'per_person' and jsonb_typeof(per_person) = 'object'));
  end if;
end $$;
comment on column app.planned_payment.split is 'equal or per_person on a shared fixed expense (BR-PLN-015); null on any other planned payment.';
comment on column app.planned_payment.per_person is 'Amount per person set by the owner: member id to amount in minor units (BR-PLN-015).';

-- A transaction that confirms an occurrence may belong to another member of the joint account (DEC-126).
do $$
begin
  if exists (select 1 from pg_constraint where conname = 'occurrence_transaction_fk' and conrelid = 'app.occurrence'::regclass) then
    alter table app.occurrence drop constraint occurrence_transaction_fk;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'occurrence_transaction_ref' and conrelid = 'app.occurrence'::regclass) then
    alter table app.occurrence add constraint occurrence_transaction_ref foreign key (transaction_id) references app.transaction (id);
  end if;
end $$;

-- DEC-148: a shared fixed expense passed to a new owner may have no category until they choose one.
alter table app.planned_payment alter column category_id drop not null;
do $$
begin
  -- DEC-262, BR-PLN-019: a planned transfer goes from account_id to destination_account_id and has no category, payer or payee.
  if exists (select 1 from information_schema.columns where table_schema = 'app' and table_name = 'planned_payment' and column_name = 'type' and domain_name = 'category_type') then
    alter table app.planned_payment alter column type type app.planned_type;
  end if;
  alter table app.planned_payment add column if not exists destination_account_id uuid references app.account (id) on delete cascade;
  alter table app.planned_payment drop constraint if exists planned_payment_category_needed;
  if not exists (select 1 from pg_constraint where conname = 'planned_payment_shape' and conrelid = 'app.planned_payment'::regclass) then
    alter table app.planned_payment add constraint planned_payment_shape check (
      case type when 'transfer' then destination_account_id is not null and destination_account_id <> account_id
                                 and category_id is null and counterparty_id is null and split is null and installment_plan_id is null
                else destination_account_id is null and (category_id is not null or split is not null) end);
  end if;
  -- Its occurrences follow it to the new owner.
  if not exists (select 1 from pg_constraint where conname = 'occurrence_payment_fk' and conrelid = 'app.occurrence'::regclass and confupdtype = 'c') then
    alter table app.occurrence drop constraint if exists occurrence_payment_fk;
    alter table app.occurrence add constraint occurrence_payment_fk foreign key (user_id, planned_payment_id)
      references app.planned_payment (user_id, id) on delete cascade on update cascade;
  end if;
end $$;

create table if not exists app.plan_member (
  id                uuid primary key default gen_random_uuid(),
  plan_id           uuid not null references app.planned_payment (id) on delete cascade,
  user_id           uuid not null references app.app_user (id) on delete cascade,
  source_account_id uuid,
  category_id       uuid,
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now(),
  version           bigint not null default 0,
  constraint plan_member_once unique (plan_id, user_id),
  constraint plan_member_source_fk foreign key (user_id, source_account_id) references app.account (user_id, id) on delete set null (source_account_id),
  constraint plan_member_category_fk foreign key (user_id, category_id) references app.category (user_id, id) on delete set null (category_id)
);
comment on table app.plan_member is 'A member''s own settings of a shared fixed expense: the source account of their share (DEC-144) and the category remembered for its payment (DEC-145).';

create table if not exists app.share_payment (
  id             uuid primary key,
  occurrence_id  uuid not null references app.occurrence (id) on delete cascade,
  user_id        uuid not null references app.app_user (id) on delete cascade,
  amount_minor   app.amount_minor not null,
  transaction_id uuid not null references app.transaction (id) on delete cascade,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  version        bigint not null default 0,
  constraint share_payment_once unique (occurrence_id, user_id)
);
comment on table app.share_payment is 'A member''s confirmed share of an occurrence of a shared fixed expense, with its amount at that time (BR-PLN-015, BR-PLN-017).';
create index if not exists share_payment_transaction_idx on app.share_payment (transaction_id);

-- DEC-227, BR-TRX-027: what the user typed, when it was in another currency than the account's.
alter table app.transaction add column if not exists original_amount_minor app.amount_minor;
alter table app.transaction add column if not exists original_currency app.currency_code references app.currency (code);
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_original' and conrelid = 'app.transaction'::regclass) then
    alter table app.transaction add constraint transaction_original check (
      (original_amount_minor is null) = (original_currency is null)
      and (original_currency is null or (type <> 'transfer' and original_currency <> currency)));
  end if;
end $$;

-- DEC-258, BR-TRX-030: the day a transaction really happened, when it was recorded later; null when it is the day it was
-- recorded. recorded_at stays the server's order: it alone says which transaction is the latest of an account.
alter table app.transaction add column if not exists occurred_on date;
comment on column app.transaction.occurred_on is 'Day it happened, up to 30 days before it was recorded; null: the day it was recorded (BR-TRX-030).';
create or replace function app.happened_at(p_day date, p_recorded timestamptz, p_zone text)
returns timestamptz language sql stable set search_path = ''
as $$ select case when p_day is null then p_recorded else (p_day + (p_recorded at time zone p_zone)::time) at time zone p_zone end $$;
comment on function app.happened_at(date, timestamptz, text) is 'When a transaction happened, for periods, rates and warranties (BR-TRX-030); the same as OccurredOn.instant of the rules module.';

-- DEC-241, BR-ACC-029: the installments a payment ahead replaced, as the rules module writes them (PrepaidPlan). DEC-301: the
-- payment of a whole credit card can replace those of several plans.
alter table app.transaction add column if not exists prepaid_plan text;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_prepaid_plan' and conrelid = 'app.transaction'::regclass
                 and pg_get_constraintdef(oid) like '%400000%') then
    alter table app.transaction drop constraint if exists transaction_prepaid_plan;
    alter table app.transaction add constraint transaction_prepaid_plan check (
      prepaid_plan is null or (origin in ('installment', 'debt', 'refund', 'cashback') and length(prepaid_plan) between 1 and 400000));
  end if;
end $$;

-- DEC-263, BR-TRX-031: how much of an expense came back, by a refund or as cashback; those are transactions of their own
-- whose origin_ref is the expense. DEC-264, BR-TRX-032: a card purchase in installments without interest.
alter table app.transaction add column if not exists refunded_minor app.amount0_minor not null default 0;
alter table app.transaction add column if not exists interest_free boolean not null default false;
comment on column app.transaction.refunded_minor is 'Part of an expense that came back to its account; spending counts what is left (BR-TRX-031).';
comment on column app.transaction.interest_free is 'The installments of the purchase have no interest (BR-TRX-032).';
create index if not exists transaction_refund_idx on app.transaction (origin_ref) where origin in ('refund', 'cashback');
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_refunded' and conrelid = 'app.transaction'::regclass) then
    alter table app.transaction add constraint transaction_refunded check (
      refunded_minor <= amount_minor and (refunded_minor = 0 or type = 'expense')
      and (origin not in ('refund', 'cashback') or (type = 'income' and origin_ref is not null))
      and (not interest_free or (type = 'expense' and installments > 1)));
  end if;
end $$;

-- DEC-295, BR-TRX-022: a database from before allowed 48 installments.
do $$
begin
  if exists (select 1 from pg_constraint where conname = 'transaction_installments_check' and conrelid = 'app.transaction'::regclass
             and pg_get_constraintdef(oid) like '%48%') then
    alter table app.transaction drop constraint transaction_installments_check;
    alter table app.transaction add constraint transaction_installments_check check (installments between 1 and 60);
  end if;
end $$;

-- DEC-271, BR-TRX-032: a card movement paid in one installment that has a month of interest, as every cash advance.
alter table app.transaction add column if not exists interest_in_one boolean not null default false;
comment on column app.transaction.interest_in_one is 'Paid in one installment, with a month of interest and a plan of its own (BR-TRX-032).';
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_interest_in_one' and conrelid = 'app.transaction'::regclass) then
    alter table app.transaction add constraint transaction_interest_in_one check (
      not interest_in_one or (installments = 1 and type in ('expense', 'transfer')));
  end if;
end $$;

-- DEC-141: a rejected repayment that stays in the borrower's account as an ordinary expense.
alter table app.transaction add column if not exists rejected_repayment boolean not null default false;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'transaction_shape' and conrelid = 'app.transaction'::regclass
                 and pg_get_constraintdef(oid) like '%rejected_repayment%') then
    alter table app.transaction drop constraint if exists transaction_shape;
    alter table app.transaction add constraint transaction_shape check (
      case type
        when 'transfer' then account_id is null and category_id is null
                        and (source_account_id is not null or author_id is null)
                        and (destination_account_id is not null or author_id is null)
                        and coalesce(source_account_id, destination_account_id) is not null
                        and source_account_id is distinct from destination_account_id
        else account_id is not null
         and (((origin = 'debt') = (category_id is null)) or ((author_id is null or rejected_repayment) and category_id is null)
              or (rejected_repayment and category_id is not null))
         and source_account_id is null and destination_account_id is null
         and destination_amount_minor is null and effective_rate is null
      end);
    alter table app.transaction drop constraint if exists transaction_payment_method;
    alter table app.transaction add constraint transaction_payment_method
      check (((origin = 'debt') = (payment_method is null)) or ((author_id is null or rejected_repayment) and payment_method is null));
  end if;
end $$;

-- Foreign keys without a delete action ("cannot delete what is in use", BR-ACC-009, BR-CAT-004, BR-TAG-002…)
-- are checked at commit, so deleting a whole profile can cascade through every path first.
do $$
declare r record;
begin
  for r in
    select c.conrelid::regclass as tbl, c.conname
    from pg_constraint c join pg_namespace n on n.oid = c.connamespace
    where n.nspname = 'app' and c.contype = 'f' and c.confdeltype = 'a' and not c.condeferrable
  loop
    execute format('alter table %s alter constraint %I deferrable initially deferred', r.tbl, r.conname);
  end loop;
end $$;

-- -----------------------------------------------------------------------------
-- 15. Indexes
-- -----------------------------------------------------------------------------
create index if not exists device_user_idx                on app.device (user_id);
create index if not exists user_search_user_idx           on app.user_search (user_id, searched_at);
create unique index if not exists friend_request_one_pending on app.friend_request (least(sender_id, receiver_id), greatest(sender_id, receiver_id)) where state = 'pending';
create index if not exists friend_request_receiver_idx     on app.friend_request (receiver_id, state);
create index if not exists friend_request_sender_idx       on app.friend_request (sender_id, state);
create index if not exists friendship_high_idx             on app.friendship (user_high);
create index if not exists user_block_blocked_idx          on app.user_block (blocked_id);
create index if not exists category_user_parent_idx       on app.category (user_id, parent_id);
create unique index if not exists category_name_unique    on app.category (user_id, type, coalesce(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), name_key) where name_key is not null;
create index if not exists counterparty_user_name_idx     on app.counterparty (user_id, name_key);
create index if not exists account_user_idx               on app.account (user_id);
create index if not exists transaction_user_recorded_idx  on app.transaction (user_id, recorded_at desc) where not deleted;
create index if not exists transaction_account_idx        on app.transaction (account_id) where account_id is not null;
create index if not exists transaction_source_idx         on app.transaction (source_account_id) where source_account_id is not null;
create index if not exists transaction_destination_idx    on app.transaction (destination_account_id) where destination_account_id is not null;
create index if not exists transaction_category_idx       on app.transaction (category_id) where category_id is not null;
create index if not exists transaction_group_idx          on app.transaction (group_id) where group_id is not null;
create index if not exists transaction_note_idx      on app.transaction (user_id, note_key) where note_key is not null;
create index if not exists transaction_tag_tag_idx        on app.transaction_tag (tag_id);
create index if not exists account_entry_transaction_idx  on app.account_entry (transaction_id);
create index if not exists account_entry_latest_idx       on app.account_entry (account_id, sequence desc) where not deleted;
create index if not exists planned_payment_destination_idx on app.planned_payment (destination_account_id) where destination_account_id is not null;
create index if not exists planned_payment_user_idx       on app.planned_payment (user_id);
create index if not exists occurrence_due_idx             on app.occurrence (due_date) where state = 'pending';
create index if not exists debt_user_due_idx              on app.debt (user_id, due_date) where status = 'active';
create index if not exists budget_user_idx                on app.budget (user_id);
create index if not exists goal_user_idx                  on app.goal (user_id);
create index if not exists notification_user_created_idx  on app.notification (user_id, created_at desc);
create unique index if not exists notification_dedupe_idx on app.notification (user_id, dedupe_key) where dedupe_key is not null;
create index if not exists command_log_received_idx       on app.command_log (received_at);
create index if not exists tombstone_user_idx             on app.tombstone (user_id, version);
create index if not exists tombstone_thing_idx            on app.tombstone (thing_kind, thing_id, version) where thing_id is not null;
create index if not exists shopping_item_list_idx         on app.shopping_item (list_id);
create index if not exists membership_user_idx            on app.membership (user_id, kind);
create unique index if not exists membership_one_owner    on app.membership (kind, thing_id) where role = 'owner';
create index if not exists invitation_thing_idx           on app.invitation (kind, thing_id, state);
create index if not exists invitation_invitee_idx         on app.invitation (invitee_id, state);
create index if not exists invitation_inviter_idx         on app.invitation (inviter_id, state);
create unique index if not exists invitation_one_pending  on app.invitation (kind, thing_id, invitee_id) where state = 'pending';
create index if not exists grp_shared_account_user_idx    on app.grp_shared_account (user_id);
create index if not exists split_share_user_idx           on app.split_share (user_id);
create index if not exists grp_activity_group_idx         on app.grp_activity (group_id, created_at desc);

-- Change-feed index on every table that has a version column.
do $$
declare r record;
begin
  for r in
    select c.table_name from information_schema.columns c
    join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
    where c.table_schema = 'app' and c.column_name = 'version' and t.table_type = 'BASE TABLE'
  loop
    execute format('create index if not exists %I on app.%I (version)', r.table_name || '_version_idx', r.table_name);
  end loop;
end $$;

-- -----------------------------------------------------------------------------
-- 16. Membership helpers (used by policies and views; bypass RLS on purpose, read only)
-- -----------------------------------------------------------------------------
-- ADR-0030: whether the current user is a member (the owner included) or the owner of a shared thing.
create or replace function app.is_member(p_kind text, p_thing_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.membership m
                 where m.kind = p_kind and m.thing_id = p_thing_id and m.user_id = app.current_user_id())
      -- A one-to-one or free group chat: its people (DEC-155).
      or (p_kind = 'chat' and exists (select 1 from app.conversation_member c
                                      where c.conversation_id = p_thing_id and c.user_id = app.current_user_id()))
$$;

create or replace function app.is_owner(p_kind text, p_thing_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.membership m
                 where m.kind = p_kind and m.thing_id = p_thing_id and m.user_id = app.current_user_id() and m.role = 'owner')
$$;

-- The names the policies of lists and groups use.
create or replace function app.is_list_owner(p_list_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select app.is_owner('list', p_list_id) $$;

create or replace function app.is_list_member(p_list_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select app.is_member('list', p_list_id) $$;

create or replace function app.is_group_owner(p_group_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select app.is_owner('group', p_group_id) $$;

create or replace function app.is_group_member(p_group_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select app.is_member('group', p_group_id) $$;

-- The table and owner column of each kind of shared thing; null for kinds whose domain is not built yet.
create or replace function app.share_table(p_kind text)
returns text language sql immutable set search_path = ''
as $$ select case p_kind when 'list' then 'shopping_list' when 'group' then 'grp' when 'account' then 'account'
                         when 'challenge' then 'challenge' end $$;

-- The name of a shared thing, for the people who take part in it or are invited to it (FR-SHR-002).
create or replace function app.thing_name(p_kind text, p_thing_id uuid)
returns text language plpgsql stable security definer set search_path = ''
as $$
declare v_name text;
begin
  if app.share_table(p_kind) is null
     or not (app.is_member(p_kind, p_thing_id) or exists (
       select 1 from app.invitation i
       where i.kind = p_kind and i.thing_id = p_thing_id and app.current_user_id() in (i.inviter_id, i.invitee_id))) then
    return null;
  end if;
  execute format('select name::text from app.%I where id = $1', app.share_table(p_kind)) into v_name using p_thing_id;
  return v_name;
end $$;

-- Rows of a shared thing get a new version, so a member who just joined downloads all of them, whatever
-- their own cursor (ADR-0002, ADR-0030).
create or replace function app.touch_thing(p_kind text, p_thing_id uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  update app.membership set updated_at = now() where kind = p_kind and thing_id = p_thing_id;
  update app.invitation set updated_at = now() where kind = p_kind and thing_id = p_thing_id and state = 'pending';
  if p_kind = 'list' then
    update app.shopping_list set updated_at = now() where id = p_thing_id;
    update app.shopping_item set updated_at = now() where list_id = p_thing_id;
  elsif p_kind = 'group' then
    update app.grp set updated_at = now() where id = p_thing_id;
    update app.grp_budget set updated_at = now() where group_id = p_thing_id;
    update app.grp_activity set updated_at = now() where group_id = p_thing_id;
    update app.split set updated_at = now() where group_id = p_thing_id;
    update app.split_share set updated_at = now() where split_id in (select id from app.split where group_id = p_thing_id);
    -- FR-GRP-004: the accounts shared before the person joined, with their history, and the expenses attached to the group.
    update app.grp_shared_account set updated_at = now() where group_id = p_thing_id;
    update app.account set updated_at = now() where id in (select account_id from app.grp_shared_account where group_id = p_thing_id);
    update app.transaction set updated_at = now() where group_id = p_thing_id or exists (
      select 1 from app.grp_shared_account s where s.group_id = p_thing_id and s.account_id in (app.transaction.account_id, app.transaction.source_account_id, app.transaction.destination_account_id));
  elsif p_kind = 'account' then
    -- ADR-0027: a new member downloads the whole history of the joint account (BR-ACC-025).
    update app.account set updated_at = now() where id = p_thing_id;
    update app.account_entry set updated_at = now() where account_id = p_thing_id;
    update app.transaction set updated_at = now() where p_thing_id in (account_id, source_account_id, destination_account_id);
    -- FR-PLN-009: its shared fixed expenses, with their dates and the parts already paid.
    update app.planned_payment set updated_at = now() where account_id = p_thing_id and split is not null;
    update app.occurrence set updated_at = now() where planned_payment_id in (select id from app.planned_payment where account_id = p_thing_id and split is not null);
    update app.share_payment set updated_at = now() where occurrence_id in (
      select o.id from app.occurrence o join app.planned_payment p on p.id = o.planned_payment_id where p.account_id = p_thing_id and p.split is not null);
    -- BR-GOL-005: and the shared goal set on it.
    update app.goal set updated_at = now() where id in (select goal_id from app.goal_account where account_id = p_thing_id);
  elsif p_kind = 'challenge' then
    -- DEC-210: a new person downloads the challenge and everyone's progress.
    update app.challenge set updated_at = now() where id = p_thing_id;
    update app.challenge_entry set updated_at = now() where challenge_id = p_thing_id;
  end if;
  update app.conversation set updated_at = now() where thing_kind = p_kind and thing_id = p_thing_id;
  update app.chat_message set updated_at = now()
  where conversation_id in (select id from app.conversation where thing_kind = p_kind and thing_id = p_thing_id);
end $$;

-- BR-SHR-004: p_user leaves a shared thing. An owner hands it to the member who joined earliest (ties by
-- user id); with nobody left, the thing is deleted. What the user contributed stays.
create or replace function app.leave_thing(p_user uuid, p_kind text, p_thing_id uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_role text;
  v_next uuid;
  v_table text := app.share_table(p_kind);
begin
  select role into v_role from app.membership
  where kind = p_kind and thing_id = p_thing_id and user_id = p_user for update;
  if v_role is null then
    return;
  end if;
  if p_kind = 'account' then
    perform app.forget_account(p_user, p_thing_id);
    if v_role = 'owner' then
      select user_id into v_next from app.membership
      where kind = p_kind and thing_id = p_thing_id and role = 'member'
      order by joined_at, user_id limit 1;
      if v_next is null then
        -- Nobody else is in it: the owner's ordinary account again, its pending invitations cancelled.
        update app.invitation set state = 'cancelled', answered_at = now()
        where kind = p_kind and thing_id = p_thing_id and state = 'pending';
        delete from app.membership where kind = p_kind and thing_id = p_thing_id and user_id = p_user;
        return;
      end if;
      perform app.hand_account_over(p_thing_id, v_next);
    end if;
    delete from app.membership where kind = p_kind and thing_id = p_thing_id and user_id = p_user;
    perform app.unshare_if_alone(p_thing_id);
    return;
  end if;
  if v_role = 'owner' then
    select user_id into v_next from app.membership
    where kind = p_kind and thing_id = p_thing_id and role = 'member'
    order by joined_at, user_id limit 1;
    if v_next is null then
      -- The thing's delete trigger removes its memberships and invitations.
      execute format('delete from app.%I where id = $1', v_table) using p_thing_id;
      return;
    end if;
    -- The owner column moves; its trigger moves the owner role (one owner at every moment).
    execute format('update app.%I set owner_id = $1 where id = $2', v_table) using v_next, p_thing_id;
  end if;
  delete from app.membership where kind = p_kind and thing_id = p_thing_id and user_id = p_user;
end $$;

-- FR-SHR-003: the current user leaves; the backend calls it.
create or replace function app.leave(p_kind text, p_thing_id uuid)
returns void language sql security definer set search_path = ''
as $$ select app.leave_thing(app.current_user_id(), p_kind, p_thing_id) $$;

-- BR-SHR-006: before a user's data or profile goes, every shared thing is handed over or left, and every
-- pending invitation the user sent or received is cancelled. In the caller's transaction.
create or replace function app.hand_over(p_user uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  update app.invitation set state = 'cancelled', answered_at = now()
  where state = 'pending' and (inviter_id = p_user or invitee_id = p_user);
  for r in select kind, thing_id from app.membership where user_id = p_user order by kind, thing_id loop
    perform app.leave_thing(p_user, r.kind, r.thing_id);
    -- BR-ACC-024: in a joint account that stays with someone else, the user's transactions stay too.
    if r.kind = 'account' then
      perform app.orphan_joint_transactions(p_user, r.thing_id);
    end if;
  end loop;
end $$;

-- AFTER INSERT OR UPDATE OF owner_id on a shared thing: its owner membership follows the owner column.
-- Argument: the kind.
create or replace function app.tg_owner_membership()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if tg_op = 'UPDATE' and new.owner_id is not distinct from old.owner_id then
    return null;
  end if;
  update app.membership set role = 'member'
  where kind = tg_argv[0] and thing_id = new.id and role = 'owner' and user_id <> new.owner_id;
  insert into app.membership (kind, thing_id, user_id, role, joined_at)
  values (tg_argv[0], new.id, new.owner_id, 'owner', now())
  on conflict (kind, thing_id, user_id) do update set role = 'owner';
  return null;
end $$;

-- AFTER DELETE of a shared thing: its memberships and invitations go with it. Argument: the kind.
create or replace function app.tg_thing_deleted()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.membership where kind = tg_argv[0] and thing_id = old.id;
  delete from app.invitation where kind = tg_argv[0] and thing_id = old.id;
  delete from app.conversation where thing_kind = tg_argv[0] and thing_id = old.id;
  return null;
end $$;

-- BEFORE INSERT OR UPDATE of a membership: the thing exists, and a user belongs to at most 5 groups (BR-GRP-004).
create or replace function app.tg_check_membership()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare v_exists boolean;
begin
  if app.share_table(new.kind) is null then
    raise exception 'shared % things are not available yet', new.kind using errcode = 'check_violation';
  end if;
  execute format('select exists (select 1 from app.%I where id = $1)', app.share_table(new.kind)) into v_exists using new.thing_id;
  if not v_exists then
    raise exception 'the shared thing does not exist' using errcode = 'foreign_key_violation';
  end if;
  -- BR-ACC-018: debt accounts are never joint, and a joint account is never shared with a group.
  if new.kind = 'account' and exists (
       select 1 from app.account a where a.id = new.thing_id
       and (a.type in ('credit_card', 'loan', 'mortgage') or exists (select 1 from app.grp_shared_account g where g.account_id = a.id))) then
    raise exception 'this account cannot be joint (BR-ACC-018)' using errcode = 'check_violation';
  end if;
  if new.kind = 'group' and (select count(*) from app.membership m
                             where m.user_id = new.user_id and m.kind = 'group' and m.id <> new.id) >= 5 then
    raise exception 'a user belongs to at most 5 groups (BR-GRP-004)' using errcode = 'check_violation';
  end if;
  return new;
end $$;

-- AFTER INSERT of a membership: a new member downloads everything of the thing.
create or replace function app.tg_membership_joined()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if new.role = 'member' then
    perform app.touch_thing(new.kind, new.thing_id);
  end if;
  return null;
end $$;

-- AFTER DELETE of a membership: the other members drop the membership, the person who left drops the
-- thing (its children follow on the device), and accounts they shared with a group leave it.
create or replace function app.tg_membership_removed()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  insert into app.tombstone (table_name, row_id, user_id, thing_kind, thing_id, version)
  values ('membership', old.id, old.user_id, old.kind, old.thing_id, nextval('app.change_seq'));
  -- An account stays with the person who still owns it (it is only no longer joint).
  if app.share_table(old.kind) is not null
     and not (old.kind = 'account' and exists (select 1 from app.account a where a.id = old.thing_id and a.user_id = old.user_id)) then
    insert into app.tombstone (table_name, row_id, user_id, version)
    values (app.share_table(old.kind), old.thing_id, old.user_id, nextval('app.change_seq'));
  end if;
  -- A member who is no longer in a joint account loses it from their budgets, goals and home card; their
  -- planned payments on it end (DEC-137). Removing the last member makes the account ordinary again
  -- (BR-ACC-025).
  if old.kind = 'account' and old.role = 'member' then
    -- The shared goal of the account goes from the person's devices with it (BR-GOL-005).
    insert into app.tombstone (table_name, row_id, user_id, version)
    select 'goal', g.goal_id, old.user_id, nextval('app.change_seq') from app.goal_account g where g.account_id = old.thing_id and g.user_id <> old.user_id;
    perform app.forget_account(old.user_id, old.thing_id);
    perform app.end_planned_payments(old.user_id, old.thing_id);
    -- The shared fixed expenses of the account go from the person's devices, with their settings (FR-PLN-009).
    insert into app.tombstone (table_name, row_id, user_id, version)
    select 'planned_payment', p.id, old.user_id, nextval('app.change_seq') from app.planned_payment p
    where p.account_id = old.thing_id and p.split is not null and p.user_id <> old.user_id;
    delete from app.plan_member pm using app.planned_payment p where pm.plan_id = p.id and p.account_id = old.thing_id and pm.user_id = old.user_id;
    perform app.unshare_if_alone(old.thing_id);
  end if;
  if old.kind = 'group' then
    perform app.leave_group(old.user_id, old.thing_id);
  end if;
  return null;
end $$;

-- BEFORE INSERT OR UPDATE of an invitation (BR-SHR-001 to BR-SHR-003): the inviter owns the thing and
-- invites a friend, with no block either way, who is not a member; members plus pending invitations stay
-- within 10, and who declined less than 7 days ago waits (BR-SHR-008). Only a pending invitation changes:
-- the invitee accepts or declines, either side cancels.
create or replace function app.tg_check_invitation()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if tg_op = 'UPDATE' then
    if old.state <> 'pending' or new.kind <> old.kind or new.thing_id <> old.thing_id
       or new.inviter_id <> old.inviter_id or new.invitee_id <> old.invitee_id then
      raise exception 'only a pending invitation changes, once (BR-SHR-001)' using errcode = 'check_violation';
    end if;
    if new.state in ('accepted', 'declined') and app.current_user_id() is distinct from old.invitee_id then
      raise exception 'only the invitee answers (BR-SHR-001)' using errcode = 'check_violation';
    end if;
    return new;
  end if;
  if new.state <> 'pending' then
    raise exception 'an invitation starts pending (BR-SHR-001)' using errcode = 'check_violation';
  end if;
  if not exists (select 1 from app.membership m
                 where m.kind = new.kind and m.thing_id = new.thing_id and m.user_id = new.inviter_id and m.role = 'owner') then
    raise exception 'only the owner invites (BR-SHR-001)' using errcode = 'check_violation';
  end if;
  if not exists (select 1 from app.friendship f
                 where f.user_low = least(new.inviter_id, new.invitee_id) and f.user_high = greatest(new.inviter_id, new.invitee_id))
     or app.is_blocked_between(new.inviter_id, new.invitee_id) then
    raise exception 'only friends are invited (BR-SHR-003)' using errcode = 'check_violation';
  end if;
  if exists (select 1 from app.membership m where m.kind = new.kind and m.thing_id = new.thing_id and m.user_id = new.invitee_id) then
    raise exception 'already a member (BR-SHR-001)' using errcode = 'check_violation';
  end if;
  if exists (select 1 from app.invitation i
             where i.kind = new.kind and i.thing_id = new.thing_id and i.invitee_id = new.invitee_id
               and i.state = 'declined' and i.answered_at > now() - interval '7 days') then
    raise exception 'declined less than 7 days ago (BR-SHR-008)' using errcode = 'check_violation';
  end if;
  if (select count(*) from app.membership m where m.kind = new.kind and m.thing_id = new.thing_id)
     + (select count(*) from app.invitation i where i.kind = new.kind and i.thing_id = new.thing_id and i.state = 'pending') >= 10 then
    raise exception 'at most 10 people (BR-SHR-002)' using errcode = 'check_violation';
  end if;
  return new;
end $$;

create or replace function app.is_split_payer(p_split_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select exists (select 1 from app.split s where s.id = p_split_id and s.user_id = app.current_user_id()) $$;

create or replace function app.is_split_party(p_split_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select app.is_split_payer(p_split_id) or exists (
    select 1 from app.split_share s where s.split_id = p_split_id and s.user_id = app.current_user_id())
$$;

-- BR-SOC-005: whether either user blocked the other. Reads both directions, so it bypasses RLS.
create or replace function app.is_blocked_between(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.user_block b
                 where (b.blocker_id = p_a and b.blocked_id = p_b) or (b.blocker_id = p_b and b.blocked_id = p_a))
$$;

-- DEC-108: whether the current user and p_user are friends.
create or replace function app.is_friend(p_user uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.friendship f
                 where f.user_low = least(p_user, app.current_user_id()) and f.user_high = greatest(p_user, app.current_user_id()))
$$;

-- BR-SOC-002: the public fields of a user, for anyone signed in except users blocked either way.
create or replace function app.public_user(p_user uuid)
returns table (id uuid, username text, first_name text, last_name text, profile_icon text, profile_photo_version integer)
language sql stable security definer set search_path = ''
as $$
  select u.id, u.username::text, u.first_name::text, u.last_name::text, u.profile_icon::text, u.profile_photo_version
  from app.app_user u
  where u.id = p_user and app.current_user_id() is not null
    and not app.is_blocked_between(u.id, app.current_user_id())
$$;

-- The public fields of a user the current user has a friendship, a friend request or a block with, so the
-- change feed can name them; a blocked user stays named on the blocker's list of blocks.
create or replace function app.related_user(p_user uuid)
returns table (id uuid, username text, first_name text, last_name text, profile_icon text, profile_photo_version integer)
language sql stable security definer set search_path = ''
as $$
  select u.id, u.username::text, u.first_name::text, u.last_name::text, u.profile_icon::text, u.profile_photo_version
  from app.app_user u
  where u.id = p_user and (
    app.is_friend(p_user)
    or exists (select 1 from app.friend_request r
               where (r.sender_id = app.current_user_id() and r.receiver_id = p_user)
                  or (r.receiver_id = app.current_user_id() and r.sender_id = p_user))
    or exists (select 1 from app.user_block b where b.blocker_id = app.current_user_id() and b.blocked_id = p_user)
    -- ADR-0030: people the current user shares a thing with, or has an invitation with.
    or exists (select 1 from app.membership m
               where m.user_id = p_user and app.is_member(m.kind, m.thing_id))
    or exists (select 1 from app.invitation i
               where (i.inviter_id = app.current_user_id() and i.invitee_id = p_user)
                  or (i.invitee_id = app.current_user_id() and i.inviter_id = p_user)
                  -- Members see who is invited to their thing.
                  or (i.invitee_id = p_user and i.state = 'pending' and app.is_member(i.kind, i.thing_id)))
    -- DEC-155: the people of the current user's one-to-one and group chats.
    or exists (select 1 from app.conversation_member m
               where m.user_id = p_user and app.is_member('chat', m.conversation_id)))
$$;

-- BR-SOC-001: users whose first name, last name or username contains every fragment (already lowercase and
-- accent-free, DEC-092), ordered by username; never the searcher or users blocked either way.
create or replace function app.search_users(p_fragments text[], p_limit integer, p_offset integer)
returns table (id uuid, username text, first_name text, last_name text, profile_icon text, profile_photo_version integer)
language sql stable security definer set search_path = ''
as $$
  select u.id, u.username::text, u.first_name::text, u.last_name::text, u.profile_icon::text, u.profile_photo_version
  from app.app_user u
  where app.current_user_id() is not null and u.id <> app.current_user_id()
    and not app.is_blocked_between(u.id, app.current_user_id())
    and not exists (
      select 1 from unnest(p_fragments) as f(fragment)
      where strpos(app.normalize_key(u.first_name), f.fragment) = 0
        and strpos(app.normalize_key(u.last_name), f.fragment) = 0
        and strpos(app.normalize_key(u.username), f.fragment) = 0)
  order by u.username, u.id
  limit least(greatest(p_limit, 0), 50) offset greatest(p_offset, 0)
$$;

-- The username of any user, or null when there is none: to block or report a user who blocked the
-- current user, and to keep the reported username (BR-SOC-005, BR-SOC-006).
create or replace function app.username_of(p_user uuid)
returns text language sql stable security definer set search_path = ''
as $$ select u.username::text from app.app_user u where u.id = p_user and app.current_user_id() is not null $$;

-- AFTER UPDATE of public fields: friendships, friend requests and blocks naming this user are touched, so
-- the other users' change feeds bring the new names, username or photo (BR-SOC-002).
create or replace function app.tg_touch_social_rows()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if (new.username, new.first_name, new.last_name, new.profile_icon, new.profile_photo_version)
     is distinct from (old.username, old.first_name, old.last_name, old.profile_icon, old.profile_photo_version) then
    update app.friendship set updated_at = now() where user_low = new.id or user_high = new.id;
    update app.friend_request set updated_at = now() where sender_id = new.id or receiver_id = new.id;
    update app.user_block set updated_at = now() where blocked_id = new.id;
  end if;
  return null;
end $$;
create or replace trigger touch_social_rows after update on app.app_user
  for each row execute function app.tg_touch_social_rows();

-- AFTER DELETE of a row two users see: one tombstone for each of them. Arguments: the two user columns.
create or replace function app.tg_record_pair_tombstone()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
  v_old jsonb := to_jsonb(old);
begin
  insert into app.tombstone (table_name, row_id, user_id, version)
  values (tg_table_name, (v_old ->> 'id')::uuid, (v_old ->> tg_argv[0])::uuid, nextval('app.change_seq')),
         (tg_table_name, (v_old ->> 'id')::uuid, (v_old ->> tg_argv[1])::uuid, nextval('app.change_seq'));
  return null;
end $$;

-- Resolves the signed-in Firebase user to the app user id, before app.user_id is set.
create or replace function app.user_id_for_firebase_uid(p_firebase_uid text)
returns uuid language sql stable security definer set search_path = ''
as $$ select u.id from app.app_user u where u.firebase_uid = p_firebase_uid $$;

-- BR-AUT-009: whether another user already has this email (letter case ignored); never says who.
create or replace function app.email_in_use(p_email text)
returns boolean language sql stable security definer set search_path = ''
as $$ select exists (select 1 from app.app_user u where u.email_key = lower(btrim(p_email)) and u.id <> app.current_user_id()) $$;

-- Exact, case-insensitive username lookup used to invite or link users; never lists users (BR-AUT-008, NFR-PRIV-002).
create or replace function app.user_id_for_username(p_username text)
returns uuid language sql stable security definer set search_path = ''
as $$ select u.id from app.app_user u where u.username = lower(btrim(p_username)) and u.id <> app.current_user_id() $$;

-- Username of the user a counterparty of the current user links (FR-CPT-005); nothing for anyone else's.
-- The link is by user, so a changed username shows the new one (BR-CPT-003).
create or replace function app.linked_username(p_counterparty_id uuid)
returns text language sql stable security definer set search_path = ''
as $$
  select u.username from app.counterparty c join app.app_user u on u.id = c.linked_user_id
  where c.id = p_counterparty_id and c.user_id = app.current_user_id()
$$;

-- AFTER UPDATE OF username: the counterparties that link this user change too, so the change feed of
-- their owners brings the new username (FR-CPT-005). Security definer: those rows belong to other users.
create or replace function app.tg_touch_linked_counterparties()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if new.username is distinct from old.username then
    update app.counterparty set updated_at = now() where linked_user_id = new.id;
  end if;
  return null;
end $$;
create or replace trigger touch_linked_counterparties after update of username on app.app_user
  for each row execute function app.tg_touch_linked_counterparties();

-- FR-SET-009, BR-SET-007 (ADR-0020): deletes the financial data of the current user, deleted rows
-- included, and restores the default categories. Kept: profile, photo, preferences, currencies, devices,
-- home cards and notification preferences. Every deleted row leaves a tombstone, so devices remove it.
-- Security definer: shared things are handed over first (BR-SHR-006), so nothing of other people goes.
create or replace function app.delete_own_data()
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_user uuid := app.current_user_id();
  r record;
begin
  if v_user is null then
    raise exception 'no current user';
  end if;
  perform app.hand_over(v_user);
  for r in
    select c.table_name from information_schema.columns c
    join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
    where c.table_schema = 'app' and c.column_name = 'user_id' and t.table_type = 'BASE TABLE'
      and c.table_name not in ('app_user', 'device', 'user_search', 'user_currency', 'home_card', 'card_setting', 'streak_day',
                               'notification_preference', 'tombstone')
    order by 1
  loop
    execute format('delete from app.%I where user_id = $1', r.table_name) using v_user;
  end loop;
  perform app.seed_default_categories(v_user);
  -- Devices learn that the data was reset from the profile row.
  update app.app_user set updated_at = now() where id = v_user;
end $$;

-- FR-SET-010, BR-SET-007 (ADR-0020): deletes the current user and, by cascade, everything they own.
-- Returns the Firebase uid, so the backend deletes the identity too. Counterparties of other users that
-- linked this user keep no link (on delete set null), and their owners' devices see the change.
create or replace function app.delete_own_profile()
returns text language plpgsql security definer set search_path = ''
as $$
declare
  v_user uuid := app.current_user_id();
  v_uid text;
begin
  if v_user is null then
    raise exception 'no current user';
  end if;
  -- BR-SHR-006: shared things pass to their members before the cascade.
  perform app.hand_over(v_user);
  delete from app.app_user where id = v_user returning firebase_uid into v_uid;
  return v_uid;
end $$;

-- -----------------------------------------------------------------------------
-- 16a. Joint accounts and membership chats (ADR-0027, ADR-0028)
-- -----------------------------------------------------------------------------
-- Whether p_user may use p_account: they own it, or it is a joint account they are a member of.
create or replace function app.account_usable(p_user uuid, p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.account a where a.id = p_account and a.user_id = p_user)
      or exists (select 1 from app.membership m where m.kind = 'account' and m.thing_id = p_account and m.user_id = p_user)
$$;

-- Whether an account is joint: someone besides its owner is a member (BR-ACC-025).
create or replace function app.is_joint(p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select exists (select 1 from app.membership m where m.kind = 'account' and m.thing_id = p_account and m.role = 'member') $$;

-- FR-ACC-016: the owner starts sharing an account; the owner membership is what invitations need.
-- BR-ACC-018 is checked by the membership trigger; the backend checks it first to answer with the rule.
create or replace function app.share_account(p_account uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if not exists (select 1 from app.account where id = p_account and user_id = app.current_user_id()) then
    raise exception 'only the owner shares an account' using errcode = 'insufficient_privilege';
  end if;
  insert into app.membership (kind, thing_id, user_id, role)
  values ('account', p_account, app.current_user_id(), 'owner')
  on conflict (kind, thing_id, user_id) do nothing;
end $$;

-- FR-CHT-003: the membership chat of a shared thing, created with its first message.
create or replace function app.membership_conversation(p_kind text, p_thing_id uuid)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare v_id uuid;
begin
  select id into v_id from app.conversation where thing_kind = p_kind and thing_id = p_thing_id;
  if v_id is null then
    insert into app.conversation (id, kind, thing_kind, thing_id) values (gen_random_uuid(), 'membership', p_kind, p_thing_id)
    on conflict (thing_kind, thing_id) do nothing;
    select id into v_id from app.conversation where thing_kind = p_kind and thing_id = p_thing_id;
  end if;
  return v_id;
end $$;

-- FR-CHT-003, BR-ACC-019: the system posts an event of p_author in the membership chat of a thing the
-- current user is a member of; the author's name is kept so the event still reads well after they leave.
create or replace function app.post_event(p_kind text, p_thing_id uuid, p_author uuid, p_event text,
                                          p_amount_minor bigint default null, p_currency text default null)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare v_id uuid := gen_random_uuid();
begin
  if not app.is_member(p_kind, p_thing_id) then
    raise exception 'only a member posts in a membership chat' using errcode = 'insufficient_privilege';
  end if;
  insert into app.chat_message (id, conversation_id, author_id, author_name, kind, event, amount_minor, currency)
  select v_id, app.membership_conversation(p_kind, p_thing_id), u.id, u.first_name || ' ' || u.last_name, 'event', p_event, p_amount_minor, p_currency
  from app.app_user u where u.id = p_author;
  -- FR-GRP-007: joins and departures are in the group's activity too.
  if p_kind = 'group' then
    insert into app.grp_activity (group_id, actor_id, kind) values (p_thing_id, p_author, p_event);
  end if;
  return v_id;
end $$;

-- BR-ACC-024: p_user's transactions in the joint account p_account stay, by "Deleted user": without
-- category, payment method, counterparty, tags or the user's own account, kept by the account's owner.
create or replace function app.orphan_joint_transactions(p_user uuid, p_account uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare v_owner uuid;
begin
  select user_id into v_owner from app.account where id = p_account;
  if v_owner is null or v_owner = p_user then
    return;
  end if;
  create temporary table if not exists pg_temp.orphaned (id uuid primary key) on commit drop;
  delete from pg_temp.orphaned;
  insert into pg_temp.orphaned
  select id from app.transaction
  where user_id = p_user and p_account in (account_id, source_account_id, destination_account_id);
  delete from app.transaction_tag where transaction_id in (select id from pg_temp.orphaned);
  delete from app.transaction_operating_cost where transaction_id in (select id from pg_temp.orphaned);
  update app.debt set shared_minor = null, shared_transaction_id = null where shared_transaction_id in (select id from pg_temp.orphaned);
  -- A split of the user's expense goes with the user; the debts it created stay with their people.
  delete from app.split where transaction_id in (select id from pg_temp.orphaned);
  update app.transaction t set
    user_id = v_owner, author_id = null, category_id = null, payment_method = null, counterparty_id = null,
    warranty_months = null, warranty_product = null, group_id = null,
    source_account_id = case when t.source_account_id = p_account or app.account_usable(v_owner, t.source_account_id) then t.source_account_id end,
    destination_account_id = case when t.destination_account_id = p_account or app.account_usable(v_owner, t.destination_account_id) then t.destination_account_id end
  where t.id in (select id from pg_temp.orphaned);
end $$;

-- What p_user loses with a joint account when they stop being in it: the account leaves their budgets,
-- goals and home card, and their own alerts go (BR-ACC-026: active planned payments were refused before).
create or replace function app.forget_account(p_user uuid, p_account uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.budget_account where user_id = p_user and account_id = p_account;
  delete from app.goal_account where user_id = p_user and account_id = p_account;
  delete from app.home_account where user_id = p_user and account_id = p_account;
  delete from app.account_member_setting where user_id = p_user and account_id = p_account;
  -- A debit card goes with the account it needs; a credit card stays without the account it was paid from (BR-ACC-027).
  update app.planned_payment set card_id = null where user_id = p_user and account_id = p_account and card_id is not null;
  delete from app.card where user_id = p_user and account_id = p_account and kind = 'debit';
  update app.card set account_id = null where user_id = p_user and account_id = p_account;
end $$;

-- Whether the current user owns p_account: its owner reads every transaction that touches it, also what
-- members who have left recorded in it (BR-ACC-025, BR-GOL-005).
create or replace function app.owns_account(p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select p_account is not null and exists (select 1 from app.account a where a.id = p_account and a.user_id = app.current_user_id()) $$;

-- BR-DBT-012: whether the current user is one of the two people of a linked debt.
create or replace function app.is_link_party(p_link uuid)
returns boolean language sql stable security definer set search_path = ''
as $$ select exists (select 1 from app.debt_link l where l.id = p_link and app.current_user_id() in (l.lender_id, l.borrower_id)) $$;

-- BR-DBT-014, DEC-142: moves the pending balance of the other side's debt of a linked debt the current
-- user is in by p_delta (a repayment counts for both at once; an adjustment applies to both). It closes at
-- 0 and opens again above it; it never goes below 0.
create or replace function app.link_outstanding(p_link uuid, p_debt uuid, p_delta bigint)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if not app.is_link_party(p_link)
     or not exists (select 1 from app.debt_link l where l.id = p_link and p_debt in (l.lender_debt_id, l.borrower_debt_id)) then
    raise exception 'not a party of the linked debt' using errcode = 'insufficient_privilege';
  end if;
  update app.debt set outstanding_minor = outstanding_minor + p_delta,
                      status = case when outstanding_minor + p_delta = 0 then 'closed' else 'active' end
  where id = p_debt;
end $$;

-- DEC-142: the pending balance of either debt of a linked debt the current user is in.
create or replace function app.link_debt_outstanding(p_link uuid, p_debt uuid)
returns bigint language sql stable security definer set search_path = ''
as $$
  select d.outstanding_minor from app.debt d join app.debt_link l on d.id in (l.lender_debt_id, l.borrower_debt_id)
  where l.id = p_link and d.id = p_debt and app.is_link_party(p_link)
$$;

-- DEC-142: a due date accepted by both, kept in each debt's history (BR-DBT-005).
create or replace function app.link_due_date(p_link uuid, p_due date)
returns void language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  if not app.is_link_party(p_link) then
    raise exception 'not a party of the linked debt' using errcode = 'insufficient_privilege';
  end if;
  for r in select d.id, d.user_id, d.due_date from app.debt d join app.debt_link l on d.id in (l.lender_debt_id, l.borrower_debt_id) where l.id = p_link loop
    insert into app.debt_due_date_change (user_id, debt_id, previous_due_date, new_due_date) values (r.user_id, r.id, r.due_date, p_due);
    update app.debt set due_date = p_due, overdue_notified = false, remind_set_at = now() where id = r.id;
  end loop;
end $$;

-- DEC-124, BR-DBT-013: a declined linked debt whose movement the lender can no longer delete stays as the
-- lender's ordinary debt, with the friend as an unlinked counterparty.
create or replace function app.unlink_debt(p_debt uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  update app.counterparty set linked_user_id = null where id = (select counterparty_id from app.debt where id = p_debt and user_id = app.current_user_id());
end $$;

-- Shared goals (BR-GOL-005, BR-GOL-006, DEC-112): a goal linked to a joint account is seen by the account's
-- members; only its owner changes it.
create or replace function app.is_shared_goal_member(p_goal uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.goal_account g where g.goal_id = p_goal and app.is_member('account', g.account_id))
$$;

-- Everyone who sees a goal the current user sees: its owner and the members of its joint account.
create or replace function app.goal_people(p_goal uuid)
returns setof uuid language sql stable security definer set search_path = ''
as $$
  select g.user_id from app.goal g
  where g.id = p_goal and (g.user_id = app.current_user_id() or app.is_shared_goal_member(p_goal))
  union
  select m.user_id from app.goal_account ga
  join app.membership m on m.kind = 'account' and m.thing_id = ga.account_id
  where ga.goal_id = p_goal and app.is_shared_goal_member(p_goal)
$$;

-- FR-GOL-006, BR-GOL-006: marks a goal the current user sees as reached and answers who is told: everyone
-- who sees it the first time, nobody afterwards.
drop function if exists app.mark_goal_reached(uuid);
create or replace function app.reach_goal(p_goal uuid)
returns setof uuid language plpgsql security definer set search_path = ''
as $$
begin
  update app.goal set reached_notified = true
  where id = p_goal and not reached_notified and (user_id = app.current_user_id() or app.is_shared_goal_member(p_goal));
  if found then
    return query select app.goal_people(p_goal);
  end if;
end $$;

-- BR-GOL-010: notes whether a goal the current user sees has half of its target, and answers who sees it the first time
-- that it has; nobody afterwards. Null means that it was not looked at yet, as every goal before this column.
alter table app.goal add column if not exists half_notified boolean;
comment on column app.goal.half_notified is 'BR-GOL-010: the goal got to half of its target, told or not. Null until the first look, which only notes it.';
create or replace function app.half_goal(p_goal uuid, p_half boolean)
returns setof uuid language plpgsql security definer set search_path = ''
as $$
begin
  update app.goal set half_notified = p_half
  where id = p_goal and half_notified is not true and (user_id = app.current_user_id() or app.is_shared_goal_member(p_goal));
  if found and p_half then
    return query select app.goal_people(p_goal);
  end if;
end $$;

-- AFTER DELETE on goal_account: the other members of the account no longer see the goal (it was deleted,
-- unlinked, or its owner left the account).
create or replace function app.tg_goal_unlinked()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  insert into app.tombstone (table_name, row_id, user_id, version)
  select 'goal', old.goal_id, m.user_id, nextval('app.change_seq')
  from app.membership m where m.kind = 'account' and m.thing_id = old.account_id and m.user_id <> old.user_id;
  return null;
end $$;

-- BR-ACC-009, DEC-123: how many planned payments of other members are charged to an account the current
-- user owns; their names stay private.
create or replace function app.member_planned_payments(p_account uuid)
returns bigint language sql stable security definer set search_path = ''
as $$
  select count(*) from app.planned_payment p
  where p_account in (p.account_id, p.destination_account_id) and p.user_id <> app.current_user_id()
    and exists (select 1 from app.account a where a.id = p_account and a.user_id = app.current_user_id())
$$;


-- FR-PLN-009: whether the current user is a member of the joint account a shared fixed expense is charged to.
create or replace function app.sees_shared_plan(p_plan uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.planned_payment p
                 where p.id = p_plan and p.split is not null and app.is_member('account', p.account_id))
$$;

create or replace function app.sees_shared_occurrence(p_occurrence uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.occurrence o where o.id = p_occurrence and app.sees_shared_plan(o.planned_payment_id))
$$;

-- DEC-126, DEC-145: a member's payment closes the occurrence for everyone; false when it was no longer pending.
create or replace function app.pay_shared_occurrence(p_occurrence uuid, p_transaction uuid, p_rate numeric)
returns boolean language plpgsql security definer set search_path = ''
as $$
begin
  if not exists (select 1 from app.transaction t where t.id = p_transaction and t.user_id = app.current_user_id()) then
    return false;
  end if;
  update app.occurrence set state = 'confirmed', transaction_id = p_transaction, effective_rate = p_rate
  where id = p_occurrence and state = 'pending' and app.sees_shared_plan(planned_payment_id);
  return found;
end $$;

-- FR-PLN-005: deleting the member's payment leaves the occurrence pending again.
create or replace function app.reopen_shared_occurrence(p_transaction uuid)
returns void language sql security definer set search_path = ''
as $$
  update app.occurrence set state = 'pending', transaction_id = null, effective_rate = null
  where transaction_id = p_transaction and app.sees_shared_plan(planned_payment_id)
    and exists (select 1 from app.transaction t where t.id = p_transaction and t.user_id = app.current_user_id())
$$;

-- An occurrence or a confirmed share of a shared fixed expense that goes reaches the members' devices too;
-- when the plan itself goes, its own tombstone does.
create or replace function app.tg_shared_plan_tombstone()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
  v_account uuid;
  v_plan uuid;
begin
  if tg_table_name = 'occurrence' then
    v_plan := old.planned_payment_id;
  else
    select o.planned_payment_id into v_plan from app.occurrence o where o.id = old.occurrence_id;
  end if;
  select p.account_id into v_account from app.planned_payment p where p.id = v_plan and p.split is not null;
  if v_account is not null then
    insert into app.tombstone (table_name, row_id, user_id, thing_kind, thing_id, version)
    values (tg_table_name, old.id, old.user_id, 'account', v_account, nextval('app.change_seq'));
  end if;
  return null;
end $$;
-- BR-GRP-002: whether the current user sees p_account because a member shares it with a group of theirs.
create or replace function app.is_group_shared_account(p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select p_account is not null and exists (
    select 1 from app.grp_shared_account s where s.account_id = p_account and app.is_group_member(s.group_id))
$$;

-- Whether p_user sees an account: their own, joint with them, or shared with a group of theirs.
-- What the caller sees, worked out once for a whole query instead of once per row: a read policy compares each row with
-- the list, so the first download of a device does not grow with everybody's rows. Same rules as the functions above.
create or replace function app.my_things(p_kind text)
returns uuid[] language sql stable security definer set search_path = ''
as $$ select array(select m.thing_id from app.membership m where m.kind = p_kind and m.user_id = app.current_user_id()) $$;
create or replace function app.my_accounts()
returns uuid[] language sql stable security definer set search_path = ''
as $$ select array(select a.id from app.account a where a.user_id = app.current_user_id()) $$;
create or replace function app.my_group_accounts()
returns uuid[] language sql stable security definer set search_path = ''
as $$ select array(select s.account_id from app.grp_shared_account s where s.group_id = any(app.my_things('group'))) $$;
create or replace function app.my_shared_plans()
returns uuid[] language sql stable security definer set search_path = ''
as $$ select array(select p.id from app.planned_payment p where p.split is not null and p.account_id = any(app.my_things('account'))) $$;

create or replace function app.sees_account(p_user uuid, p_account uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select p_account is not null and (
    exists (select 1 from app.account a where a.id = p_account and a.user_id = p_user)
    or exists (select 1 from app.membership m where m.kind = 'account' and m.thing_id = p_account and m.user_id = p_user)
    or exists (select 1 from app.grp_shared_account s
               join app.membership m on m.kind = 'group' and m.thing_id = s.group_id and m.user_id = p_user
               where s.account_id = p_account))
$$;

-- Whether p_user sees a transaction: their own, one of an account they see, or one attached to a group of theirs.
create or replace function app.sees_transaction(p_user uuid, p_transaction uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (
    select 1 from app.transaction t
    where t.id = p_transaction and (
      t.user_id = p_user or app.sees_account(p_user, t.account_id) or app.sees_account(p_user, t.source_account_id)
      or app.sees_account(p_user, t.destination_account_id)
      or (t.group_id is not null and exists (
        select 1 from app.membership m where m.kind = 'group' and m.thing_id = t.group_id and m.user_id = p_user))))
$$;

-- BR-GOL-005: the name of the author of a joint account's transaction the current user sees, kept when
-- the author left the account, so their contributions still read under their name.
create or replace function app.joint_author_name(p_transaction uuid)
returns text language sql stable security definer set search_path = ''
as $$
  select u.first_name || ' ' || u.last_name from app.transaction t join app.app_user u on u.id = t.author_id
  where t.id = p_transaction and app.sees_transaction(app.current_user_id(), t.id)
$$;

-- BR-GRP-005: p_user's devices remove the accounts and transactions they no longer see.
create or replace function app.hide_from(p_user uuid, p_accounts uuid[], p_transactions uuid[])
returns void language plpgsql security definer set search_path = ''
as $$
begin
  insert into app.tombstone (table_name, row_id, user_id, version)
  select 'account', a, p_user, nextval('app.change_seq') from unnest(p_accounts) a where not app.sees_account(p_user, a);
  insert into app.tombstone (table_name, row_id, user_id, version)
  select 'transaction', t, p_user, nextval('app.change_seq') from unnest(p_transactions) t where not app.sees_transaction(p_user, t);
end $$;

-- The transactions of an account, on either side.
create or replace function app.account_transactions(p_account uuid)
returns uuid[] language sql stable security definer set search_path = ''
as $$
  select coalesce(array_agg(t.id), '{}') from app.transaction t
  where p_account in (t.account_id, t.source_account_id, t.destination_account_id)
$$;

-- AFTER INSERT on grp_shared_account: a joint account is never shared with a group (BR-ACC-018); the
-- group's members download the account and its whole history (FR-GRP-004).
create or replace function app.tg_group_share_added()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if app.is_joint(new.account_id) then
    raise exception 'a joint account is not shared with a group (BR-ACC-018)' using errcode = 'check_violation';
  end if;
  update app.account set updated_at = now() where id = new.account_id;
  update app.transaction set updated_at = now() where new.account_id in (account_id, source_account_id, destination_account_id);
  return null;
end $$;

-- AFTER DELETE on grp_shared_account: the other members no longer see the account (BR-GRP-005).
create or replace function app.tg_group_share_removed()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  for r in select m.user_id from app.membership m where m.kind = 'group' and m.thing_id = old.group_id and m.user_id <> old.user_id loop
    perform app.hide_from(r.user_id, array[old.account_id], app.account_transactions(old.account_id));
  end loop;
  return null;
end $$;

-- AFTER UPDATE OF group_id on a transaction: the members of the group it left no longer see it (DEC-138).
create or replace function app.tg_group_detached()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  if old.group_id is not null and old.group_id is distinct from new.group_id then
    for r in select m.user_id from app.membership m where m.kind = 'group' and m.thing_id = old.group_id and m.user_id <> new.user_id loop
      perform app.hide_from(r.user_id, '{}', array[new.id]);
    end loop;
  end if;
  return null;
end $$;

-- AFTER UPDATE of the accounts of a transaction: corrected into an account of its owner alone, the people who saw it
-- through the account it left no longer see it (BR-ACC-018, BR-GRP-005).
create or replace function app.tg_transaction_moved()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
  r record;
  v_left uuid[] := array(select a from unnest(array[old.account_id, old.source_account_id, old.destination_account_id]) a
                         where a is not null and a not in (select b from unnest(array[new.account_id, new.source_account_id, new.destination_account_id]) b where b is not null));
begin
  if cardinality(v_left) = 0 then return null; end if;
  for r in select m.user_id from app.membership m where m.kind = 'account' and m.thing_id = any(v_left) and m.user_id <> new.user_id
           union
           select m.user_id from app.grp_shared_account s join app.membership m on m.kind = 'group' and m.thing_id = s.group_id
           where s.account_id = any(v_left) and m.user_id <> new.user_id loop
    perform app.hide_from(r.user_id, '{}', array[new.id]);
  end loop;
  return null;
end $$;

-- AFTER INSERT on a transaction: it appears in the activity of every group its accounts are shared with (FR-GRP-007).
create or replace function app.tg_group_transaction_activity()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  insert into app.grp_activity (group_id, actor_id, kind, target_id)
  select distinct s.group_id, new.user_id, 'transaction', new.id
  from app.grp_shared_account s
  where s.account_id in (new.account_id, new.source_account_id, new.destination_account_id);
  return null;
end $$;

-- AFTER INSERT on a debt record: a repayment of a debt that came from a split appears in its group's activity.
create or replace function app.tg_group_repayment_activity()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if new.action = 'repay' then
    insert into app.grp_activity (group_id, actor_id, kind, target_id)
    select s.group_id, new.user_id, 'repayment', s.id
    from app.debt d join app.split_share sh on sh.id = d.split_share_id join app.split s on s.id = sh.split_id
    where d.id = new.debt_id and s.group_id is not null;  -- a split between friends has no group (DEC-209)
  end if;
  return null;
end $$;

-- BR-GRP-005, DEC-138: someone who is no longer in a group stops sharing with it and loses what it showed.
create or replace function app.leave_group(p_user uuid, p_group uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.grp_shared_account where group_id = p_group and user_id = p_user;
  -- DEC-139: the expenses the person attached stay in the group's history and budgets; their shares still
  -- waiting for an answer are cancelled; debts already accepted stay as they are.
  update app.split_share set state = 'cancelled', decided_at = now()
  where user_id = p_user and state = 'pending' and split_id in (select id from app.split where group_id = p_group);
  perform app.hide_from(
    p_user,
    array(select account_id from app.grp_shared_account where group_id = p_group),
    array(select t.id from app.transaction t where t.group_id = p_group
          union
          select unnest(app.account_transactions(s.account_id)) from app.grp_shared_account s where s.group_id = p_group));
end $$;

-- DEC-139: the payers of the shares p_user has not answered yet in p_group, who are told when p_user leaves.
create or replace function app.pending_share_payers(p_group uuid, p_user uuid)
returns setof uuid language sql stable security definer set search_path = ''
as $$
  select distinct s.user_id from app.split_share sh join app.split s on s.id = sh.split_id
  where s.group_id = p_group and sh.user_id = p_user and sh.state = 'pending' and s.user_id <> p_user
    and (app.current_user_id() = p_user or app.is_owner('group', p_group))
$$;

-- BEFORE DELETE of a group: while its members still exist, they lose its shared accounts and attached
-- expenses (BR-GRP-005), before any cascade.
create or replace function app.tg_group_closing()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.grp_shared_account where group_id = old.id;
  update app.transaction set group_id = null where group_id = old.id;
  return old;
end $$;

-- DEC-138: the counterparty p_user has for p_other, linked to them; created with their name when missing.
create or replace function app.linked_counterparty(p_user uuid, p_other uuid)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare v_id uuid;
begin
  select id into v_id from app.counterparty where user_id = p_user and linked_user_id = p_other order by created_at, id limit 1;
  if v_id is null then
    v_id := gen_random_uuid();
    insert into app.counterparty (id, user_id, first_name, last_name, linked_user_id)
    select v_id, p_user, u.first_name, u.last_name, u.id from app.app_user u where u.id = p_other;
  end if;
  return v_id;
end $$;

-- BR-GRP-006: how much of an expense others owe already.
create or replace function app.shared_with_others(p_transaction uuid)
returns bigint language sql stable security definer set search_path = ''
as $$ select coalesce(sum(d.shared_minor), 0)::bigint from app.debt d where d.shared_transaction_id = p_transaction $$;

-- BR-GRP-006, DEC-142: an adjustment both accepted is also what each of them spent, when the debt is a part of a shared expense.
create or replace function app.link_adjust_shared(p_link uuid, p_delta bigint)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if not app.is_link_party(p_link) then
    raise exception 'not a party of the linked debt' using errcode = 'insufficient_privilege';
  end if;
  update app.debt d set shared_minor = greatest(0, d.shared_minor + p_delta)
  from app.debt_link l where l.id = p_link and d.id in (l.lender_debt_id, l.borrower_debt_id) and d.shared_minor is not null;
end $$;

-- DEC-138: whether the expense of a share of the current user can still become debts: 'deleted' when the
-- payer deleted it, 'payer_account' when its account is not the payer's own, 'changed' when the
-- expense is now lower than the parts asked, otherwise 'ok'.
create or replace function app.split_expense_state(p_share uuid)
returns text language sql stable security definer set search_path = ''
as $$
  select case when t.deleted then 'deleted' when not exists (select 1 from app.account a where a.id = t.account_id and a.user_id = s.user_id) then 'payer_account'
              when sh.amount_minor + app.shared_with_others(t.id) > t.amount_minor then 'changed' else 'ok' end
  from app.split_share sh join app.split s on s.id = sh.split_id join app.transaction t on t.id = s.transaction_id
  where sh.id = p_share and sh.user_id = app.current_user_id()
$$;

-- DEC-113: the current user's counterparty for p_other, linked to them; created with their name when missing.
create or replace function app.counterparty_for(p_other uuid)
returns uuid language sql security definer set search_path = ''
as $$ select app.linked_counterparty(app.current_user_id(), p_other) where app.current_user_id() is not null $$;

-- FR-GRP-006, DEC-138: the current user accepts their pending share. Their borrowed debt goes to p_account
-- with p_due; the payer's lent debt to the expense's account with the same date; both in the expense's
-- currency, which each of them gets when missing, without moving money. The share is an expense of p_category for them, on the
-- date of the expense, and no longer one of the payer (BR-GRP-006).
drop function if exists app.accept_split_share(uuid, uuid, date, uuid, uuid);
create or replace function app.accept_split_share(p_share uuid, p_account uuid, p_due date, p_member_debt uuid, p_payer_debt uuid, p_category uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_member uuid := app.current_user_id();
  v_payer uuid;
  v_amount bigint;
  v_currency text;
  v_payer_account uuid;
  v_expense uuid;
  v_spent_at timestamptz;
begin
  select s.user_id, sh.amount_minor, t.currency, t.account_id, t.id, app.happened_at(t.occurred_on, t.recorded_at, t.recorded_zone) into v_payer, v_amount, v_currency, v_payer_account, v_expense, v_spent_at
  from app.split_share sh
  join app.split s on s.id = sh.split_id
  join app.transaction t on t.id = s.transaction_id
  where sh.id = p_share and sh.user_id = v_member and sh.state = 'pending'
  for update of sh;
  if v_payer is null then
    raise exception 'no pending share of the current user' using errcode = 'no_data_found';
  end if;
  insert into app.user_currency (user_id, code) values (v_member, v_currency), (v_payer, v_currency) on conflict do nothing;
  insert into app.debt (id, user_id, kind, source, counterparty_id, account_id, currency, principal_minor, outstanding_minor,
                        due_date, status, split_share_id, shared_minor, shared_transaction_id, shared_at, shared_category_id)
  values (p_member_debt, v_member, 'borrowed', 'person', app.linked_counterparty(v_member, v_payer), p_account, v_currency,
          v_amount, v_amount, p_due, 'active', p_share, v_amount, null, v_spent_at, p_category),
         (p_payer_debt, v_payer, 'lent', 'person', app.linked_counterparty(v_payer, v_member), v_payer_account, v_currency,
          v_amount, v_amount, p_due, 'active', p_share, v_amount, v_expense, null, null);
  -- DEC-219: both debts are one linked debt, so a repayment reaches the payer, who confirms it.
  insert into app.debt_link (id, lender_id, borrower_id, lender_debt_id, borrower_debt_id, currency, amount_minor, due_date, state)
  values (p_payer_debt, v_payer, v_member, p_payer_debt, p_member_debt, v_currency, v_amount, p_due, 'accepted');
  update app.split_share set state = 'accepted', decided_at = now() where id = p_share;
end $$;

-- DEC-137: when the owner removes a member, the member's planned payments charged to the joint account
-- end: pending occurrences go; one that never became a transaction or was skipped goes whole; one with
-- confirmed occurrences ends on the date of the last of them.
create or replace function app.end_planned_payments(p_user uuid, p_account uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  for r in select id, frequency from app.planned_payment where user_id = p_user and p_account in (account_id, destination_account_id) loop
    delete from app.occurrence where planned_payment_id = r.id and state = 'pending';
    if not exists (select 1 from app.occurrence where planned_payment_id = r.id and state = 'confirmed') then
      delete from app.occurrence where planned_payment_id = r.id;
      delete from app.planned_payment where id = r.id;
    elsif r.frequency <> 'one_time' then
      update app.planned_payment set rec_end = 'until_date', rec_count = null,
        rec_until = (select max(due_date) from app.occurrence where planned_payment_id = r.id)
      where id = r.id;
    end if;
  end loop;
end $$;

-- BR-SHR-004 for a joint account: the owner hands it to p_next with the account's history. p_next's own
-- alerts become the account's; the name stays unique among p_next's accounts and its currency becomes one
-- of p_next's (DEC-137).
create or replace function app.hand_account_over(p_account uuid, p_next uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_account record;
  v_setting record;
  v_name text;
  v_n integer := 1;
begin
  select * into v_account from app.account where id = p_account for update;
  select * into v_setting from app.account_member_setting where account_id = p_account and user_id = p_next;
  insert into app.user_currency (user_id, code) values (p_next, v_account.currency) on conflict do nothing;
  v_name := v_account.name;
  while exists (select 1 from app.account where user_id = p_next and name_key = app.normalize_key(v_name)) loop
    v_n := v_n + 1;
    v_name := left(v_account.name, 30 - char_length(' (' || v_n || ')')) || ' (' || v_n || ')';
  end loop;
  delete from app.alert_state where account_id = p_account;
  delete from app.account_member_setting where account_id = p_account and user_id = p_next;
  update app.account set
    user_id = p_next, name = v_name, excluded_from_statistics = false,
    min_alert_enabled = coalesce(v_setting.min_alert_enabled, false),
    min_alert_threshold_minor = v_setting.min_alert_threshold_minor,
    max_alert_enabled = coalesce(v_setting.max_alert_enabled, false),
    max_alert_threshold_minor = v_setting.max_alert_threshold_minor
  where id = p_account;
  -- The owner membership follows (one owner at every moment).
  update app.membership set role = 'member' where kind = 'account' and thing_id = p_account and role = 'owner';
  update app.membership set role = 'owner' where kind = 'account' and thing_id = p_account and user_id = p_next;
  perform app.hand_shared_plans_over(p_account, p_next);
end $$;

-- DEC-148: the current user's shared fixed expenses that pass to another member if the user leaves their
-- joint account now: to whom, whether that member will have to choose a category, and who stays. Read
-- before leaving or deleting, to tell everyone after commit.
create or replace function app.shared_plans_to_hand_over()
returns table (plan_id uuid, name text, account_id uuid, next_owner uuid, no_category boolean, members uuid[])
language sql stable security definer set search_path = ''
as $$
  with next as (
    select a.id as account_id,
           (select m.user_id from app.membership m where m.kind = 'account' and m.thing_id = a.id and m.role = 'member'
            order by m.joined_at, m.user_id limit 1) as next_owner
    from app.account a where a.user_id = app.current_user_id()
  )
  select p.id, p.name::text, p.account_id, n.next_owner,
         not exists (select 1 from app.plan_member pm where pm.plan_id = p.id and pm.user_id = n.next_owner and pm.category_id is not null)
         and not exists (select 1 from app.category theirs
                         join app.category mine on mine.user_id = n.next_owner and mine.default_key = theirs.default_key
                         where theirs.id = p.category_id and theirs.default_key is not null),
         array(select m.user_id from app.membership m
               where m.kind = 'account' and m.thing_id = p.account_id and m.user_id <> app.current_user_id() order by m.user_id)
  from app.planned_payment p join next n on n.account_id = p.account_id
  where p.split is not null and p.user_id = app.current_user_id() and n.next_owner is not null
  order by p.id
$$;

-- DEC-148: the shared fixed expenses of a joint account pass with it to its new owner p_next, with their
-- occurrences. Their category becomes one of p_next's: the one p_next last paid it with; otherwise, for a
-- category of the default catalog, p_next's category of the same entry; otherwise none until p_next
-- chooses one. Counterparty and tags were the former owner's and go.
create or replace function app.hand_shared_plans_over(p_account uuid, p_next uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
  r record;
  v_category uuid;
begin
  for r in select p.id, p.category_id from app.planned_payment p
           where p.account_id = p_account and p.split is not null and p.user_id <> p_next
           order by p.id for update loop
    select coalesce(
      (select pm.category_id from app.plan_member pm where pm.plan_id = r.id and pm.user_id = p_next),
      (select mine.id from app.category theirs
       join app.category mine on mine.user_id = p_next and mine.default_key = theirs.default_key
       where theirs.id = r.category_id and theirs.default_key is not null))
    into v_category;
    delete from app.planned_payment_tag where planned_payment_id = r.id;
    update app.planned_payment set user_id = p_next, category_id = v_category, counterparty_id = null where id = r.id;
  end loop;
end $$;

-- A joint account with nobody but its owner and no pending invitation is an ordinary account again
-- (BR-ACC-025): the owner membership goes, the chat stays for when it is shared again.
create or replace function app.unshare_if_alone(p_account uuid)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if not exists (select 1 from app.membership where kind = 'account' and thing_id = p_account and role = 'member')
     and not exists (select 1 from app.invitation where kind = 'account' and thing_id = p_account and state = 'pending') then
    delete from app.membership where kind = 'account' and thing_id = p_account and role = 'owner';
  end if;
end $$;

-- -----------------------------------------------------------------------------
-- 17. Integrity triggers (one rule each)
-- -----------------------------------------------------------------------------
-- BR-CAT-002, BR-CAT-008, BR-CAT-011: a subcategory's parent is a top-level category that serves for the same.
create or replace function app.tg_check_category_parent()
returns trigger language plpgsql set search_path = ''
as $$
declare v_parent record;
begin
  -- What a category serves for is taken along by its subcategories (tg_category_family).
  if new.parent_id is null then
    return new;
  end if;
  select c.parent_id, c.type, c.both_types into v_parent from app.category c where c.id = new.parent_id;
  if v_parent.parent_id is not null then
    raise exception 'subcategories cannot have subcategories (BR-CAT-002)' using errcode = 'check_violation';
  end if;
  if v_parent.type <> new.type or v_parent.both_types <> new.both_types then
    raise exception 'a subcategory takes its parent''s type' using errcode = 'check_violation';
  end if;
  if exists (select 1 from app.category c where c.parent_id = new.id) then
    raise exception 'a category with subcategories cannot become a subcategory' using errcode = 'check_violation';
  end if;
  return new;
end $$;

-- BR-CAT-011: the subcategories of a category serve for the same it does.
create or replace function app.tg_category_family()
returns trigger language plpgsql set search_path = ''
as $$
begin
  update app.category c set type = new.type, both_types = new.both_types
  where c.parent_id = new.id and (c.type <> new.type or c.both_types <> new.both_types);
  return null;
end $$;

-- BR-TRX-003, BR-TRX-005, BR-TRX-026, BR-CAT-008: types, payment methods and categories fit together.
create or replace function app.tg_check_transaction_rules()
returns trigger language plpgsql set search_path = ''
as $$
declare
  v_method  app.payment_method;
  v_account app.account_type;
  v_category_type text;
  -- BR-TRX-031: what came back of an expense goes to its account and has its category.
  v_side text := case when new.origin in ('refund', 'cashback') then 'expense' else new.type end;
begin
  -- BR-DBT-010: debt movements have no payment method and no category to check.
  if new.origin <> 'debt' then
  select * into v_method from app.payment_method m where m.code = new.payment_method;
  if not (case new.type when 'income' then v_method.allowed_for_income
                        when 'expense' then v_method.allowed_for_expense
                        else v_method.allowed_for_transfer end) then
    raise exception 'payment method % is not allowed for %', new.payment_method, new.type using errcode = 'check_violation';
  end if;
  end if;
  if new.type <> 'transfer' then
    select t.* into v_account from app.account a join app.account_type t on t.code = a.type where a.id = new.account_id;
    -- BR-TRX-034: the cashback of a card is the only income it takes, and no other account takes it.
    if new.origin = 'card_cashback' and (new.type <> 'income' or v_account.code <> 'credit_card') then
      raise exception 'only a credit card takes its cashback (BR-TRX-034)' using errcode = 'check_violation';
    end if;
    if (v_side = 'income' and not v_account.accepts_income and new.origin <> 'card_cashback') or (v_side = 'expense' and not v_account.accepts_expense) then
      raise exception 'account type % does not accept %', v_account.code, new.type using errcode = 'check_violation';
    end if;
    if new.origin <> 'debt' and (new.type = 'expense' and v_account.code = 'credit_card') <> (new.payment_method = 'credit_card') then
      raise exception 'credit card payment method only and always on credit card expenses (BR-TRX-026)' using errcode = 'check_violation';
    end if;
    if new.payment_method = 'debit_card' and v_account.code not in ('savings', 'checking', 'general') then
      raise exception 'a debit card pays from a savings, checking or general account (BR-TRX-028)' using errcode = 'check_violation';
    end if;
    -- BR-CAT-011: a category for both types has the type of the record it is in.
    select case when c.both_types then v_side else c.type end into v_category_type from app.category c where c.id = new.category_id;
    if new.origin <> 'debt' and v_category_type <> v_side then
      raise exception 'category type must match the transaction type (BR-CAT-008)' using errcode = 'check_violation';
    end if;
  end if;
  return new;
end $$;

-- BR-GOL-002, DEC-330: only savings and general accounts are linked to goals.
create or replace function app.tg_check_goal_account()
returns trigger language plpgsql set search_path = ''
as $$
begin
  if not exists (select 1 from app.account a where a.id = new.account_id and a.type in ('savings', 'general')) then
    raise exception 'only savings and general accounts can be linked to a goal (BR-GOL-002)' using errcode = 'check_violation';
  end if;
  return new;
end $$;

-- BR-GRP-003: at commit, the shares of a split add up exactly to the expense amount.
create or replace function app.tg_check_split_total()
returns trigger language plpgsql set search_path = ''
as $$
declare
  v_split_id uuid := coalesce(new.split_id, old.split_id);
  v_amount bigint;
  v_total  bigint;
begin
  select t.amount_minor into v_amount
  from app.split s join app.transaction t on t.id = s.transaction_id
  where s.id = v_split_id;
  if v_amount is null then
    return null; -- the split itself was deleted
  end if;
  select coalesce(sum(amount_minor), 0) into v_total from app.split_share where split_id = v_split_id;
  if v_total <> v_amount then
    raise exception 'split shares add up to %, the expense is % (BR-GRP-003)', v_total, v_amount using errcode = 'check_violation';
  end if;
  return null;
end $$;

-- BEFORE INSERT of a transaction: its author is whoever records it (BR-ACC-021).
create or replace function app.tg_transaction_author()
returns trigger language plpgsql set search_path = ''
as $$
begin
  new.author_id := coalesce(new.author_id, new.user_id);
  return new;
end $$;

-- BEFORE INSERT OR UPDATE: every account column named in the arguments is one the row's user may use,
-- their own or a joint account they are a member of (ADR-0027). A value that did not change is not
-- checked again, so rows that keep an account their user left can still change in other columns.
create or replace function app.tg_check_account_usable()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
  v_column text;
  v_new uuid;
begin
  foreach v_column in array tg_argv loop
    v_new := (to_jsonb(new) ->> v_column)::uuid;
    continue when v_new is null;
    continue when tg_op = 'UPDATE' and new.user_id = old.user_id and v_new = (to_jsonb(old) ->> v_column)::uuid;
    if not app.account_usable(new.user_id, v_new) then
      raise exception 'the account is neither the user''s nor joint with them' using errcode = 'foreign_key_violation';
    end if;
  end loop;
  return new;
end $$;

-- BEFORE UPDATE of an account by a member who is not its owner: only its balance and sequence change,
-- as recording a transaction does (BR-ACC-021: the owner manages the account, FR-ACC-021).
create or replace function app.tg_account_member_update()
returns trigger language plpgsql set search_path = ''
as $$
declare v_ledger constant text[] := array['balance_minor', 'last_sequence', 'updated_at', 'version', 'name_key'];
begin
  if app.current_user_id() is not null and old.user_id <> app.current_user_id() and new.user_id = old.user_id
     and (to_jsonb(new) - v_ledger) <> (to_jsonb(old) - v_ledger) then
    raise exception 'only the owner changes the account' using errcode = 'insufficient_privilege';
  end if;
  return new;
end $$;

-- BEFORE UPDATE of a chat message: when the author's profile is deleted (the foreign key clears author_id),
-- the name goes too and the message reads "Deleted user" (BR-CHT-006).
-- Chats (FR-CHT-001 to FR-CHT-004, BR-CHT-004, BR-CHT-005, DEC-155).
-- Whether the current user sees a chat: its people, or the members of its shared thing.
create or replace function app.in_conversation(p_conversation uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (select 1 from app.conversation c
                 where c.id = p_conversation
                   and case when c.kind = 'membership' then app.is_member(c.thing_kind, c.thing_id)
                            else app.is_member('chat', c.id) end)
$$;

-- BR-STK-001, BR-SOC-002: the days of anyone's personal streak; the backend turns them into the two numbers
-- of the public profile and never shows the days.
create or replace function app.streak_days_of(p_user uuid)
returns setof date language sql stable security definer set search_path = ''
as $$ select day from app.streak_day where user_id = p_user $$;

-- BR-STK-001: today in that user's profile zone, by the server's clock.
create or replace function app.streak_today_of(p_user uuid)
returns date language sql stable security definer set search_path = ''
as $$ select (now() at time zone time_zone)::date from app.app_user where id = p_user $$;

-- BR-STK-002, DEC-158: the Bogotá days each person wrote in a one-to-one chat of the current user, deleted
-- messages included, with the day the two became friends (null when they are not friends now).
create or replace function app.chat_streak_days(p_conversation uuid)
returns table (author_id uuid, day date, friends_since date)
language sql stable security definer set search_path = ''
as $$
  select m.author_id, (m.received_at at time zone 'America/Bogota')::date,
         (select (f.created_at at time zone 'America/Bogota')::date from app.friendship f
          join app.conversation_member a on a.conversation_id = c.id join app.conversation_member b on b.conversation_id = c.id
          where a.user_id < b.user_id and f.user_low = a.user_id and f.user_high = b.user_id)
  from app.conversation c join app.chat_message m on m.conversation_id = c.id
  where c.id = p_conversation and c.kind = 'direct' and m.kind = 'text' and m.author_id is not null
    and app.is_member('chat', c.id)
$$;

-- ADR-0028: whether [p_user] sees a chat, asked by the instance that holds the user's socket (system role).
create or replace function app.sees_conversation(p_user uuid, p_conversation uuid)
returns boolean language sql stable set search_path = ''
as $$
  select exists (select 1 from app.conversation_member m where m.conversation_id = p_conversation and m.user_id = p_user)
      or exists (select 1 from app.conversation c join app.membership s on s.kind = c.thing_kind and s.thing_id = c.thing_id
                 where c.id = p_conversation and s.user_id = p_user)
$$;

-- BR-CHT-002: when the server received the current user's messages of the last [p_seconds], every chat.
create or replace function app.my_recent_messages(p_seconds integer)
returns setof timestamptz language sql stable security definer set search_path = ''
as $$
  select received_at from app.chat_message
  where author_id = app.current_user_id() and kind = 'text' and received_at > now() - make_interval(secs => p_seconds)
$$;

-- Whether the current user writes in a chat now (BR-CHT-004): one to one, friends without a block.
create or replace function app.can_write(p_conversation uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select app.in_conversation(p_conversation) and coalesce((
    select case when c.kind <> 'direct' then true
                else exists (select 1 from app.conversation_member o
                             where o.conversation_id = c.id and o.user_id <> app.current_user_id()
                               and app.is_friend(o.user_id) and not app.is_blocked_between(o.user_id, app.current_user_id()))
           end
    from app.conversation c where c.id = p_conversation), false)
$$;

-- The one-to-one chat with a friend, created once (FR-CHT-001).
create or replace function app.open_direct_chat(p_other uuid)
returns uuid language plpgsql security definer set search_path = ''
as $$
declare
  v_me  uuid := app.current_user_id();
  v_key text := least(v_me, p_other)::text || ':' || greatest(v_me, p_other)::text;
  v_id  uuid;
begin
  select id into v_id from app.conversation where direct_key = v_key;
  if v_id is not null then
    return v_id;
  end if;
  if v_me is null or p_other = v_me or not app.is_friend(p_other) or app.is_blocked_between(v_me, p_other) then
    raise exception 'BR-CHT-004: one-to-one chats are between friends without a block' using errcode = '42501';
  end if;
  insert into app.conversation (id, kind, direct_key) values (gen_random_uuid(), 'direct', v_key)
  on conflict (direct_key) where direct_key is not null do nothing
  returning id into v_id;
  if v_id is null then
    select id into v_id from app.conversation where direct_key = v_key;
    return v_id;
  end if;
  insert into app.conversation_member (conversation_id, user_id, role) values (v_id, v_me, 'member'), (v_id, p_other, 'member');
  return v_id;
end $$;

-- A free group chat with the creator as manager and friends of theirs (BR-CHT-005).
create or replace function app.create_group_chat(p_id uuid, p_name text, p_people uuid[])
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_me uuid := app.current_user_id();
  v_person uuid;
begin
  if v_me is null or cardinality(p_people) < 1 or cardinality(p_people) > 9 then
    raise exception 'BR-CHT-005: a group chat has 2 to 10 people' using errcode = '23514';
  end if;
  foreach v_person in array p_people loop
    if v_person = v_me or not app.is_friend(v_person) then
      raise exception 'BR-CHT-005: only friends of the creator are added' using errcode = '42501';
    end if;
  end loop;
  insert into app.conversation (id, kind, name) values (p_id, 'group', p_name);
  insert into app.conversation_member (conversation_id, user_id, role, joined_at) values (p_id, v_me, 'manager', now());
  insert into app.conversation_member (conversation_id, user_id, role, joined_at)
  select p_id, u, 'member', now() + (ord * interval '1 microsecond') from unnest(p_people) with ordinality as t(u, ord);
end $$;

-- The manager adds friends of theirs, up to 10 people (BR-CHT-005).
create or replace function app.add_to_group_chat(p_conversation uuid, p_people uuid[])
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_me uuid := app.current_user_id();
  v_person uuid;
begin
  if not exists (select 1 from app.conversation_member where conversation_id = p_conversation and user_id = v_me and role = 'manager') then
    raise exception 'BR-CHT-005: only the manager adds people' using errcode = '42501';
  end if;
  foreach v_person in array p_people loop
    if not app.is_friend(v_person) then
      raise exception 'BR-CHT-005: only friends of the manager are added' using errcode = '42501';
    end if;
  end loop;
  insert into app.conversation_member (conversation_id, user_id, role, joined_at)
  select p_conversation, u, 'member', now() + (ord * interval '1 microsecond') from unnest(p_people) with ordinality as t(u, ord)
  on conflict (conversation_id, user_id) do nothing;
  if (select count(*) from app.conversation_member where conversation_id = p_conversation) > 10 then
    raise exception 'BR-CHT-005: at most 10 people' using errcode = '23514';
  end if;
end $$;

-- A person leaves a group chat, or the manager removes them. The manager's place goes to the person who
-- joined earliest; with nobody left the chat is deleted (BR-CHT-005).
create or replace function app.leave_group_chat(p_conversation uuid, p_user uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
  v_me uuid := app.current_user_id();
begin
  if p_user <> v_me and not exists (select 1 from app.conversation_member
                                    where conversation_id = p_conversation and user_id = v_me and role = 'manager') then
    raise exception 'BR-CHT-005: only the manager removes people' using errcode = '42501';
  end if;
  -- The trigger on conversation_member hands the chat over or deletes it.
  delete from app.conversation_member where conversation_id = p_conversation and user_id = p_user;
end $$;

create or replace function app.chat_after_member_left(p_conversation uuid, p_role text)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if (select kind from app.conversation where id = p_conversation) <> 'group' then
    return;
  end if;
  if not exists (select 1 from app.conversation_member where conversation_id = p_conversation) then
    delete from app.conversation where id = p_conversation;
  elsif p_role = 'manager' then
    update app.conversation_member set role = 'manager'
    where id = (select id from app.conversation_member where conversation_id = p_conversation order by joined_at, user_id limit 1);
  end if;
end $$;

-- A deleted profile leaves its group chats the same way (BR-CHT-005, BR-CHT-006).
create or replace function app.tg_conversation_member_gone()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if exists (select 1 from app.conversation where id = old.conversation_id) then
    perform app.chat_after_member_left(old.conversation_id, old.role);
  end if;
  return null;
end $$;

create or replace function app.tg_chat_author_deleted()
returns trigger language plpgsql set search_path = ''
as $$
begin
  if new.author_id is null and old.author_id is not null then
    new.author_name := null;
  end if;
  return new;
end $$;

-- -----------------------------------------------------------------------------
-- 18. Trigger wiring
-- -----------------------------------------------------------------------------
-- Every synced table (one with version and updated_at columns) is stamped on insert and update.
do $$
declare r record;
begin
  for r in
    select c.table_name from information_schema.columns c
    join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
    where c.table_schema = 'app' and c.column_name = 'version' and t.table_type = 'BASE TABLE'
      and exists (select 1 from information_schema.columns u
                  where u.table_schema = 'app' and u.table_name = c.table_name and u.column_name = 'updated_at')
  loop
    execute format('create or replace trigger touch_row before insert or update on app.%I
                    for each row execute function app.tg_touch_row()', r.table_name);
  end loop;
end $$;

-- Tombstones for synced rows that are physically deleted: (table, owner column, scope, scope column).
do $$
declare r record;
begin
  for r in
    select * from (values
      ('category', 'user_id', 'none', ''), ('tag', 'user_id', 'none', ''), ('counterparty', 'user_id', 'none', ''),
      ('account', 'user_id', 'none', ''), ('card', 'user_id', 'none', ''), ('installment_plan', 'user_id', 'none', ''),
      -- The moves of a pocket go with it on the device.
      ('pocket', 'user_id', 'none', ''),
      -- Transactions are only removed physically when the user deletes all data (FR-SET-009).
      ('transaction', 'user_id', 'none', ''),
      ('planned_payment', 'user_id', 'none', ''), ('occurrence', 'user_id', 'none', ''),
      ('debt', 'user_id', 'none', ''), ('debt_record', 'user_id', 'none', ''), ('debt_due_date_change', 'user_id', 'none', ''),
      ('budget', 'user_id', 'none', ''), ('goal', 'user_id', 'none', ''), ('notification', 'user_id', 'none', ''),
      ('shopping_list', 'owner_id', 'list', 'id'), ('shopping_item', 'created_by', 'list', 'list_id'),
      ('grp', 'owner_id', 'group', 'id'), ('grp_budget', 'created_by', 'group', 'group_id'),
      ('challenge', 'owner_id', 'challenge', 'id'), ('challenge_entry', 'user_id', 'challenge', 'challenge_id'),
      ('split', 'user_id', 'group', 'group_id'), ('split_share', 'user_id', 'none', ''),
      ('debt_link', 'lender_id', 'none', ''),
      -- Someone who leaves a chat, or is removed, reaches their devices and those of the rest (DEC-155).
      ('conversation_member', 'user_id', 'chat', 'conversation_id'),
      ('plan_member', 'user_id', 'none', ''), ('share_payment', 'user_id', 'none', ''),
      ('grp_activity', 'actor_id', 'group', 'group_id'),
      ('user_block', 'blocker_id', 'none', '')
    ) as v(table_name, owner_column, scope, scope_column)
  loop
    execute format('create or replace trigger record_tombstone after delete on app.%I
                    for each row execute function app.tg_record_tombstone(%L, %L, %L)',
                   r.table_name, r.owner_column, r.scope, r.scope_column);
  end loop;
end $$;

create or replace trigger record_tombstone after delete on app.friendship
  for each row execute function app.tg_record_pair_tombstone('user_low', 'user_high');
create or replace trigger record_tombstone after delete on app.friend_request
  for each row execute function app.tg_record_pair_tombstone('sender_id', 'receiver_id');

-- Child rows bump their parent: (child table, parent table, parent key, child foreign key).
do $$
declare r record;
begin
  for r in
    select * from (values
      ('transaction_tag', 'transaction', 'id', 'transaction_id'),
      ('transaction_operating_cost', 'transaction', 'id', 'transaction_id'),
      ('planned_payment_tag', 'planned_payment', 'id', 'planned_payment_id'),
      ('installment', 'installment_plan', 'id', 'plan_id'),
      ('budget_category', 'budget', 'id', 'budget_id'),
      ('budget_account', 'budget', 'id', 'budget_id'),
      ('budget_tag', 'budget', 'id', 'budget_id'),
      ('goal_account', 'goal', 'id', 'goal_id'),
      ('goal_pocket', 'goal', 'id', 'goal_id'),
      ('home_card', 'app_user', 'id', 'user_id'),
      ('card_setting', 'app_user', 'id', 'user_id'),
      ('home_account', 'app_user', 'id', 'user_id'),
      ('notification_preference', 'app_user', 'id', 'user_id')
    ) as v(child, parent, parent_key, child_key)
  loop
    execute format('create or replace trigger touch_parent after insert or update or delete on app.%I
                    for each row execute function app.tg_touch_parent(%L, %L, %L)',
                   r.child, r.parent, r.parent_key, r.child_key);
  end loop;
end $$;
-- An account shared with a group is synced as its own row (DEC-138); the group is no longer touched.
drop trigger if exists touch_parent on app.grp_shared_account;

-- Caps: (table, foreign key, maximum, extra condition).
do $$
declare r record;
begin
  for r in
    select * from (values
      ('transaction_tag', 'transaction_id', 3, ''),          -- BR-TRX-006
      ('planned_payment_tag', 'planned_payment_id', 3, ''),  -- BR-PLN
      ('home_account', 'user_id', 3, '')                     -- BR-HOM-001
    ) as v(table_name, fk, max_rows, extra)
  loop
    execute format('create or replace trigger %I before insert or update on app.%I
                    for each row execute function app.tg_check_max_rows(%L, %L, %L)',
                   'max_rows_' || r.fk, r.table_name, r.fk, r.max_rows, r.extra);
  end loop;
end $$;

-- ADR-0030: shared things, their owner membership, their members and their invitations.
do $$
declare r record;
begin
  for r in select * from (values ('shopping_list', 'list'), ('grp', 'group'), ('challenge', 'challenge')) as v(table_name, kind) loop
    execute format('create or replace trigger owner_membership after insert or update of owner_id on app.%I
                    for each row execute function app.tg_owner_membership(%L)', r.table_name, r.kind);
    execute format('create or replace trigger thing_deleted after delete on app.%I
                    for each row execute function app.tg_thing_deleted(%L)', r.table_name, r.kind);
  end loop;
end $$;
create or replace trigger check_membership before insert or update on app.membership
  for each row execute function app.tg_check_membership();

-- FR-GOL-010: whether a challenge is still open, for the people in it and those invited to it (an
-- invitee does not read the challenge until joining); null for anyone else.
create or replace function app.challenge_open(p_challenge uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
  select c.closed_at is null from app.challenge c
  where c.id = p_challenge
    and (app.is_member('challenge', c.id) or exists (
      select 1 from app.invitation i where i.kind = 'challenge' and i.thing_id = c.id and app.current_user_id() in (i.inviter_id, i.invitee_id)))
$$;

-- DEC-210: whoever is no longer in a challenge takes their goal out of it.
create or replace function app.tg_challenge_member_gone()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
  if old.kind = 'challenge' then
    delete from app.challenge_entry where challenge_id = old.thing_id and user_id = old.user_id;
  end if;
  return null;
end $$;
create or replace trigger challenge_member_gone after delete on app.membership
  for each row execute function app.tg_challenge_member_gone();

-- BR-GOL-007: deleting a goal leaves the open challenge it takes part in; a closed one keeps its result.
create or replace function app.tg_goal_leaves_challenge()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare r record;
begin
  for r in select e.user_id, e.challenge_id from app.challenge_entry e join app.challenge c on c.id = e.challenge_id
           where e.goal_id = old.id and c.closed_at is null loop
    perform app.leave_thing(r.user_id, 'challenge', r.challenge_id);
  end loop;
  return null;
end $$;
create or replace trigger goal_leaves_challenge after delete on app.goal
  for each row execute function app.tg_goal_leaves_challenge();
create or replace trigger membership_joined after insert on app.membership
  for each row execute function app.tg_membership_joined();
create or replace trigger membership_removed after delete on app.membership
  for each row execute function app.tg_membership_removed();
create or replace trigger check_invitation before insert or update on app.invitation
  for each row execute function app.tg_check_invitation();
create or replace trigger record_tombstone after delete on app.invitation
  for each row execute function app.tg_record_pair_tombstone('inviter_id', 'invitee_id');

create or replace trigger check_parent before insert or update of parent_id, type, both_types on app.category
  for each row execute function app.tg_check_category_parent();
create or replace trigger take_family after update of type, both_types on app.category
  for each row when (new.parent_id is null) execute function app.tg_category_family();

-- BR-CAT-007: a default category keeps the type and nature of the catalog, and stays that default entry.
create or replace function app.tg_check_category_default()
returns trigger language plpgsql set search_path = ''
as $$
declare v_default record;
begin
  if tg_op = 'UPDATE' and new.default_key is distinct from old.default_key then
    raise exception 'the default entry of a category cannot change'
      using errcode = 'check_violation', constraint = 'category_default_fixed';
  end if;
  if new.default_key is not null then
    select type, nature into v_default from app.default_category where key = new.default_key;
    if new.type <> v_default.type or new.nature <> v_default.nature then
      raise exception 'type and nature of a default category are fixed'
        using errcode = 'check_violation', constraint = 'category_default_fixed';
    end if;
  end if;
  return new;
end $$;
create or replace trigger check_default before insert or update of default_key, type, nature on app.category
  for each row execute function app.tg_check_category_default();

create or replace trigger check_rules before insert or update of type, account_id, category_id, payment_method on app.transaction
  for each row execute function app.tg_check_transaction_rules();

create or replace trigger check_savings before insert or update on app.goal_account
  for each row execute function app.tg_check_goal_account();

do $$
begin
  if not exists (select 1 from pg_trigger where tgname = 'check_split_total' and tgrelid = 'app.split_share'::regclass) then
    create constraint trigger check_split_total after insert or update or delete on app.split_share
      deferrable initially deferred for each row execute function app.tg_check_split_total();
  end if;
end $$;

-- Joint accounts (ADR-0027).
create or replace trigger transaction_author before insert on app.transaction
  for each row execute function app.tg_transaction_author();
create or replace trigger member_update before update on app.account
  for each row execute function app.tg_account_member_update();
create or replace trigger thing_deleted after delete on app.account
  for each row execute function app.tg_thing_deleted('account');
create or replace trigger chat_author_deleted before update of author_id on app.chat_message
  for each row execute function app.tg_chat_author_deleted();
create or replace trigger conversation_member_gone after delete on app.conversation_member
  for each row execute function app.tg_conversation_member_gone();
-- A linked debt that goes reaches the friend's devices too.
create or replace trigger record_borrower_tombstone after delete on app.debt_link
  for each row execute function app.tg_record_tombstone('borrower_id', 'none', '');
-- A shared fixed expense, its occurrences and its confirmed shares that go reach every member's devices.
create or replace trigger record_member_tombstone after delete on app.planned_payment
  for each row when (old.split is not null) execute function app.tg_record_tombstone('user_id', 'account', 'account_id');
create or replace trigger record_member_tombstone after delete on app.occurrence
  for each row execute function app.tg_shared_plan_tombstone();
create or replace trigger record_member_tombstone after delete on app.share_payment
  for each row execute function app.tg_shared_plan_tombstone();
create or replace trigger goal_unlinked after delete on app.goal_account
  for each row execute function app.tg_goal_unlinked();
create or replace trigger group_closing before delete on app.grp
  for each row execute function app.tg_group_closing();
create or replace trigger group_share_added after insert on app.grp_shared_account
  for each row execute function app.tg_group_share_added();
create or replace trigger group_share_removed after delete on app.grp_shared_account
  for each row execute function app.tg_group_share_removed();
create or replace trigger record_tombstone after delete on app.grp_shared_account
  for each row execute function app.tg_record_tombstone('user_id', 'group', 'group_id');
create or replace trigger group_detached after update of group_id on app.transaction
  for each row execute function app.tg_group_detached();
create or replace trigger transaction_moved after update of account_id, source_account_id, destination_account_id on app.transaction
  for each row execute function app.tg_transaction_moved();
create or replace trigger group_transaction_activity after insert on app.transaction
  for each row execute function app.tg_group_transaction_activity();
create or replace trigger group_repayment_activity after insert on app.debt_record
  for each row execute function app.tg_group_repayment_activity();
do $$
declare r record;
begin
  for r in
    select * from (values
      ('transaction', '''account_id'', ''source_account_id'', ''destination_account_id'''),
      ('planned_payment', '''account_id'', ''destination_account_id'''), ('budget_account', '''account_id'''), ('goal_account', '''account_id'''),
      ('home_account', '''account_id'''), ('card', '''account_id'''), ('alert_state', '''account_id'''), ('debt', '''account_id'''), ('debt_record', '''account_id''')
    ) as v(table_name, columns)
  loop
    execute format('create or replace trigger check_account_usable before insert or update on app.%I
                    for each row execute function app.tg_check_account_usable(%s)', r.table_name, r.columns);
  end loop;
end $$;

-- -----------------------------------------------------------------------------
-- 19. Row level security
-- -----------------------------------------------------------------------------
-- Enable RLS on every table of the schema.
do $$
declare r record;
begin
  for r in select tablename from pg_tables where schemaname = 'app' loop
    execute format('alter table app.%I enable row level security', r.tablename);
  end loop;
end $$;

-- Creates (or recreates) one policy; keeps every policy statement idempotent.
create or replace function app.set_policy(p_table text, p_name text, p_command text, p_role text,
                                          p_using text, p_check text default null)
returns void language plpgsql set search_path = ''
as $$
begin
  execute format('drop policy if exists %I on app.%I', p_name, p_table);
  execute format('create policy %I on app.%I for %s to %I %s %s', p_name, p_table, p_command, p_role,
                 case when p_using is not null then 'using (' || p_using || ')' else '' end,
                 case when p_check is not null then 'with check (' || p_check || ')' else '' end);
end $$;

do $$
declare
  r record;
  own constant text := 'user_id = app.current_user_id()';
begin
  -- yfa_system: every row of every table.
  for r in select tablename from pg_tables where schemaname = 'app' loop
    perform app.set_policy(r.tablename, 'system_all', 'all', 'yfa_system', 'true', 'true');
  end loop;

  -- Catalogs and rates: read only for the backend.
  for r in select unnest(array['currency', 'account_type', 'transaction_type', 'payment_method',
                               'notification_type', 'card_kind', 'icon_catalog', 'default_category',
                               'exchange_rate']) as t loop
    perform app.set_policy(r.t, 'backend_read', 'select', 'yfa_backend', 'true');
  end loop;

  -- Tables owned by one user: the backend sees and changes only the current user's rows.
  for r in select unnest(array['device', 'user_currency', 'category', 'tag', 'counterparty', 'account', 'card', 'pocket', 'pocket_move', 'goal_pocket',
                               'alert_state', 'transaction', 'transaction_tag', 'transaction_operating_cost', 'account_entry',
                               'installment_plan', 'installment', 'planned_payment', 'planned_payment_tag',
                               'occurrence', 'debt', 'debt_record', 'debt_due_date_change', 'budget',
                               'budget_category', 'budget_account', 'budget_tag', 'budget_period_state',
                               'goal', 'goal_account', 'home_card', 'home_account', 'card_setting', 'streak_day', 'notification',
                               'notification_preference', 'command_log', 'user_search', 'plan_member',
                               'share_payment']) as t loop
    perform app.set_policy(r.t, 'backend_own', 'all', 'yfa_backend', own, own);
  end loop;

  -- Profile: own row only; registration inserts the row whose id was set as app.user_id.
  perform app.set_policy('app_user', 'backend_own', 'all', 'yfa_backend', 'id = app.current_user_id()', 'id = app.current_user_id()');

  -- Tombstones: own rows and those of the shared things the user is a member of.
  perform app.set_policy('tombstone', 'backend_read', 'select', 'yfa_backend',
    'user_id = app.current_user_id() or (thing_id is not null and app.is_member(thing_kind, thing_id))');

  -- Memberships (ADR-0030): seen by the members of the thing; a member joins only in the transaction that
  -- accepts their invitation (an old acceptance does not bring back a removed member); a member leaves, or
  -- the owner removes a member. The owner leaves through app.leave.
  perform app.set_policy('membership', 'backend_read', 'select', 'yfa_backend',
    'user_id = app.current_user_id() or app.is_member(kind, thing_id)');
  perform app.set_policy('membership', 'backend_join', 'insert', 'yfa_backend', null,
    'user_id = app.current_user_id() and role = ''member'' and exists (select 1 from app.invitation i
       where i.kind = membership.kind and i.thing_id = membership.thing_id and i.invitee_id = app.current_user_id() and i.state = ''accepted'' and i.answered_at = now())');
  perform app.set_policy('membership', 'backend_leave_or_remove', 'delete', 'yfa_backend',
    'role = ''member'' and (user_id = app.current_user_id() or app.is_owner(kind, thing_id))');

  -- Invitations (BR-SHR-001): seen by both people and by the members; the owner invites and cancels,
  -- the invitee answers (the trigger checks which change each may make).
  perform app.set_policy('invitation', 'backend_read', 'select', 'yfa_backend',
    'app.current_user_id() in (inviter_id, invitee_id) or app.is_member(kind, thing_id)');
  perform app.set_policy('invitation', 'backend_invite', 'insert', 'yfa_backend', null,
    'inviter_id = app.current_user_id() and app.is_owner(kind, thing_id)');
  perform app.set_policy('invitation', 'backend_answer_or_cancel', 'update', 'yfa_backend',
    'app.current_user_id() in (inviter_id, invitee_id)', 'app.current_user_id() in (inviter_id, invitee_id)');

  -- Shopping lists (BR-SHP-002): the owner edits the list; members edit items. An invitee sees only the
  -- invitation, with the list's name (FR-SHR-002).
  perform app.set_policy('shopping_list', 'backend_read', 'select', 'yfa_backend',
    'owner_id = app.current_user_id() or app.is_list_member(id)');
  perform app.set_policy('shopping_list', 'backend_insert', 'insert', 'yfa_backend', null, 'owner_id = app.current_user_id()');
  perform app.set_policy('shopping_list', 'backend_update', 'update', 'yfa_backend',
    'owner_id = app.current_user_id()', 'owner_id = app.current_user_id()');
  perform app.set_policy('shopping_list', 'backend_delete', 'delete', 'yfa_backend', 'owner_id = app.current_user_id()');

  perform app.set_policy('shopping_item', 'backend_members', 'all', 'yfa_backend',
    'app.is_list_member(list_id)', 'app.is_list_member(list_id)');

  -- Savings challenges (DEC-210, BR-GOL-007): the people in it read it; the creator writes it. Each person
  -- writes only their own entry; the others read its percentage.
  perform app.set_policy('challenge', 'backend_read', 'select', 'yfa_backend',
    'owner_id = app.current_user_id() or app.is_member(''challenge'', id)');
  perform app.set_policy('challenge', 'backend_insert', 'insert', 'yfa_backend', null, 'owner_id = app.current_user_id()');
  perform app.set_policy('challenge', 'backend_update', 'update', 'yfa_backend',
    'owner_id = app.current_user_id()', 'owner_id = app.current_user_id()');
  perform app.set_policy('challenge', 'backend_delete', 'delete', 'yfa_backend', 'owner_id = app.current_user_id()');
  perform app.set_policy('challenge_entry', 'backend_read', 'select', 'yfa_backend', 'app.is_member(''challenge'', challenge_id)');
  perform app.set_policy('challenge_entry', 'backend_own', 'all', 'yfa_backend',
    'user_id = app.current_user_id()', 'user_id = app.current_user_id() and app.is_member(''challenge'', challenge_id)');

  -- Groups (BR-GRP-001, BR-GRP-002).
  perform app.set_policy('grp', 'backend_read', 'select', 'yfa_backend',
    'owner_id = app.current_user_id() or app.is_group_member(id)');
  perform app.set_policy('grp', 'backend_insert', 'insert', 'yfa_backend', null, 'owner_id = app.current_user_id()');
  -- The owner edits the group but cannot give it away: ownership moves only by succession (BR-SHR-004).
  perform app.set_policy('grp', 'backend_update', 'update', 'yfa_backend',
    'owner_id = app.current_user_id()', 'owner_id = app.current_user_id()');
  perform app.set_policy('grp', 'backend_delete', 'delete', 'yfa_backend', 'owner_id = app.current_user_id()');

  perform app.set_policy('grp_shared_account', 'backend_read', 'select', 'yfa_backend', 'app.is_group_member(group_id)');
  perform app.set_policy('grp_shared_account', 'backend_share', 'insert', 'yfa_backend', null,
    'user_id = app.current_user_id() and app.is_group_member(group_id)');
  perform app.set_policy('grp_shared_account', 'backend_unshare', 'delete', 'yfa_backend', own);

  -- DEC-139: every member sees the group's budgets; only the owner creates, changes or deletes them.
  drop policy if exists backend_members on app.grp_budget;
  perform app.set_policy('grp_budget', 'backend_read', 'select', 'yfa_backend', 'app.is_group_member(group_id)');
  perform app.set_policy('grp_budget', 'backend_owner', 'all', 'yfa_backend',
    'app.is_group_owner(group_id)', 'app.is_group_owner(group_id)');
  perform app.set_policy('grp_budget_period_state', 'backend_read', 'select', 'yfa_backend',
    'exists (select 1 from app.grp_budget b where b.id = budget_id)');
  perform app.set_policy('grp_activity', 'backend_read', 'select', 'yfa_backend', 'app.is_group_member(group_id)');
  perform app.set_policy('grp_activity', 'backend_insert', 'insert', 'yfa_backend', null,
    'actor_id = app.current_user_id() and app.is_group_member(group_id)');

  -- Social (SOC): requests are seen by both users; friendships by both friends; blocks only by the blocker.
  perform app.set_policy('friend_request', 'backend_read', 'select', 'yfa_backend',
    'sender_id = app.current_user_id() or receiver_id = app.current_user_id()');
  perform app.set_policy('friend_request', 'backend_send', 'insert', 'yfa_backend', null, 'sender_id = app.current_user_id()');
  perform app.set_policy('friend_request', 'backend_answer', 'update', 'yfa_backend',
    'sender_id = app.current_user_id() or receiver_id = app.current_user_id()',
    'sender_id = app.current_user_id() or receiver_id = app.current_user_id()');
  perform app.set_policy('friendship', 'backend_read', 'select', 'yfa_backend',
    'app.current_user_id() in (user_low, user_high)');
  perform app.set_policy('friendship', 'backend_insert', 'insert', 'yfa_backend', null,
    'app.current_user_id() in (user_low, user_high)');
  perform app.set_policy('friendship', 'backend_delete', 'delete', 'yfa_backend',
    'app.current_user_id() in (user_low, user_high)');
  perform app.set_policy('user_block', 'backend_own', 'all', 'yfa_backend',
    'blocker_id = app.current_user_id()', 'blocker_id = app.current_user_id()');
  -- Reports are written, never read, by the backend.
  perform app.set_policy('user_report', 'backend_insert', 'insert', 'yfa_backend', null, 'reporter_id = app.current_user_id()');

  -- Splits (FR-GRP-006): the payer manages the split; each member answers their own share.
  perform app.set_policy('split', 'backend_read', 'select', 'yfa_backend', 'app.is_split_party(id)');
  -- DEC-209: a split with friends belongs to no group.
  perform app.set_policy('split', 'backend_payer', 'all', 'yfa_backend', own, own || ' and (group_id is null or app.is_group_member(group_id))');
  perform app.set_policy('split_share', 'backend_read', 'select', 'yfa_backend', 'app.is_split_party(split_id)');
  perform app.set_policy('split_share', 'backend_payer_write', 'insert', 'yfa_backend', null, 'app.is_split_payer(split_id)');
  perform app.set_policy('split_share', 'backend_payer_delete', 'delete', 'yfa_backend', 'app.is_split_payer(split_id)');
  perform app.set_policy('split_share', 'backend_answer', 'update', 'yfa_backend',
    'user_id = app.current_user_id() or app.is_split_payer(split_id)',
    'user_id = app.current_user_id() or app.is_split_payer(split_id)');
end $$;

-- Joint accounts (ADR-0027): members read the account, its entries and every transaction that touches
-- it; they write entries and the balance when they record, never the account's own data (trigger
-- member_update). Each member's alerts are their own. Membership chats are read by the members
-- (BR-CHT-004); the system posts their events through app.post_event.
do $$
declare
begin
  perform app.set_policy('account', 'backend_member_read', 'select', 'yfa_backend', 'id = any((select app.my_things(''account''))::uuid[])');
  perform app.set_policy('account', 'backend_member_ledger', 'update', 'yfa_backend',
    'app.is_member(''account'', id)', 'app.is_member(''account'', id)');
  perform app.set_policy('account_entry', 'backend_member_read', 'select', 'yfa_backend', 'account_id = any((select app.my_things(''account''))::uuid[])');
  -- DEC-164: the limits of a card are seen and recorded by the card's owner.
  perform app.set_policy('credit_limit_change', 'backend_read', 'select', 'yfa_backend',
    'exists (select 1 from app.account a where a.id = account_id and a.user_id = app.current_user_id())');
  perform app.set_policy('credit_limit_change', 'backend_owner_insert', 'insert', 'yfa_backend', null,
    'user_id = app.current_user_id() and exists (select 1 from app.account a where a.id = account_id and a.user_id = app.current_user_id())');
  perform app.set_policy('account_entry', 'backend_member_insert', 'insert', 'yfa_backend', null, 'app.is_member(''account'', account_id)');
  perform app.set_policy('account_entry', 'backend_member_update', 'update', 'yfa_backend',
    'app.is_member(''account'', account_id)', 'app.is_member(''account'', account_id)');
  perform app.set_policy('transaction', 'backend_member_read', 'select', 'yfa_backend',
    'account_id = any((select app.my_things(''account''))::uuid[]) or source_account_id = any((select app.my_things(''account''))::uuid[]) '
    || 'or destination_account_id = any((select app.my_things(''account''))::uuid[])');
  perform app.set_policy('account_member_setting', 'backend_own', 'all', 'yfa_backend',
    'user_id = app.current_user_id()', 'user_id = app.current_user_id() and app.is_member(''account'', account_id)');
  -- Chats: their people, or the members of their shared thing (BR-CHT-004, DEC-155).
  perform app.set_policy('conversation', 'backend_read', 'select', 'yfa_backend', 'app.in_conversation(id)');
  perform app.set_policy('conversation', 'backend_rename', 'update', 'yfa_backend',
    'kind = ''group'' and exists (select 1 from app.conversation_member m where m.conversation_id = id and m.user_id = app.current_user_id() and m.role = ''manager'')',
    'kind = ''group''');
  perform app.set_policy('conversation_member', 'backend_read', 'select', 'yfa_backend', 'app.in_conversation(conversation_id)');
  perform app.set_policy('chat_message', 'backend_read', 'select', 'yfa_backend', 'app.in_conversation(conversation_id)');
  perform app.set_policy('chat_message', 'backend_write', 'insert', 'yfa_backend', null,
    'author_id = app.current_user_id() and kind = ''text'' and app.can_write(conversation_id)');
  perform app.set_policy('chat_message', 'backend_change', 'update', 'yfa_backend',
    'author_id = app.current_user_id() and kind = ''text''', 'author_id = app.current_user_id() and kind = ''text''');
end $$;
-- Groups (BR-GRP-002): members read the accounts others share with the group and their transactions, and
-- the expenses attached to it; nothing else of anyone's finances.
do $$
begin
  perform app.set_policy('account', 'backend_group_read', 'select', 'yfa_backend', 'id = any((select app.my_group_accounts())::uuid[])');
  perform app.set_policy('transaction', 'backend_group_read', 'select', 'yfa_backend',
    'account_id = any((select app.my_group_accounts())::uuid[]) or source_account_id = any((select app.my_group_accounts())::uuid[]) '
    || 'or destination_account_id = any((select app.my_group_accounts())::uuid[]) or group_id = any((select app.my_things(''group''))::uuid[])');
  perform app.set_policy('transaction', 'backend_account_owner_read', 'select', 'yfa_backend',
    'account_id = any((select app.my_accounts())::uuid[]) or source_account_id = any((select app.my_accounts())::uuid[]) '
    || 'or destination_account_id = any((select app.my_accounts())::uuid[])');
  -- Linked debts (BR-DBT-012): both people see the link and its history; each writes what is theirs.
  perform app.set_policy('debt_link', 'backend_parties', 'all', 'yfa_backend',
    'app.current_user_id() in (lender_id, borrower_id)', 'app.current_user_id() in (lender_id, borrower_id)');
  perform app.set_policy('debt_link_event', 'backend_parties', 'all', 'yfa_backend', 'app.is_link_party(link_id)', 'app.is_link_party(link_id)');
  -- Shared goals (BR-GOL-005): the members of the joint account read the goal set on it and its link.
  perform app.set_policy('goal', 'backend_member_read', 'select', 'yfa_backend', 'app.is_shared_goal_member(id)');
  perform app.set_policy('goal_account', 'backend_member_read', 'select', 'yfa_backend', 'app.is_member(''account'', account_id)');
  -- Shared fixed expenses (FR-PLN-009 to FR-PLN-011): the members of the joint account read the plan, its
  -- occurrences and who confirmed their share; each writes only their own rows.
  perform app.set_policy('planned_payment', 'backend_member_read', 'select', 'yfa_backend', 'split is not null and account_id = any((select app.my_things(''account''))::uuid[])');
  perform app.set_policy('occurrence', 'backend_member_read', 'select', 'yfa_backend', 'planned_payment_id = any((select app.my_shared_plans())::uuid[])');
  perform app.set_policy('share_payment', 'backend_member_read', 'select', 'yfa_backend', 'app.sees_shared_occurrence(occurrence_id)');
  -- FR-GRP-005: any member's change evaluates the group's budget alerts and keeps their state.
  perform app.set_policy('grp_budget_period_state', 'backend_write', 'all', 'yfa_backend',
    'exists (select 1 from app.grp_budget b where b.id = budget_id)', 'exists (select 1 from app.grp_budget b where b.id = budget_id)');
  -- DEC-138: cancelling a split takes its entries out of the activity.
  perform app.set_policy('grp_activity', 'backend_split_delete', 'delete', 'yfa_backend',
    'app.is_group_member(group_id) and target_id is not null and app.is_split_payer(target_id)');
end $$;

-- -----------------------------------------------------------------------------
-- 20. Sharing views (read-only projections; run with the owner's rights and filter by app.user_id)
-- -----------------------------------------------------------------------------
-- Names of the people the user shares a list or a group with (and the user).
create or replace view app.user_directory as
select u.id, u.username, u.first_name, u.last_name, u.profile_icon, u.profile_photo_version
from app.app_user u
where u.id = app.current_user_id()
   or exists (select 1 from app.membership m where m.user_id = u.id and app.is_member(m.kind, m.thing_id))
   or exists (select 1 from app.invitation i
              where (i.inviter_id = u.id and i.invitee_id = app.current_user_id())
                 or (i.invitee_id = u.id and app.is_member(i.kind, i.thing_id)));
comment on view app.user_directory is 'People visible to the current user: companions in shared things and invitations; photo at profile-photos/{id}.webp (BR-AUT-011).';

-- Replaced by memberships and invitations (ADR-0030); no policy or view uses them any more.
drop function if exists app.is_list_invitee(uuid);
drop function if exists app.is_group_invitee(uuid);

-- Accounts other members share with the user's groups (read only, BR-GRP-002).
create or replace view app.shared_account as
select s.group_id, a.id, a.user_id, a.name, a.type, a.currency, a.color, a.balance_minor, a.updated_at, a.version
from app.grp_shared_account s
join app.account a on a.id = s.account_id
where app.is_group_member(s.group_id);

-- Transactions visible to group members: those of shared accounts and expenses attached to a group.
create or replace view app.shared_transaction as
select g.group_id, t.id, t.user_id, t.type, t.amount_minor, t.currency, t.account_id, t.source_account_id,
       t.destination_account_id, t.destination_amount_minor, t.note, t.recorded_at, t.recorded_zone,
       coalesce(c.name, dc.name_en) as category_name_en, coalesce(c.name, dc.name_es) as category_name_es,
       c.icon as category_icon, t.updated_at, t.version
from app.transaction t
left join app.category c on c.id = t.category_id
left join app.default_category dc on dc.key = c.default_key
join lateral (
  select s.group_id from app.grp_shared_account s
  where s.account_id in (t.account_id, t.source_account_id, t.destination_account_id)
  union
  select t.group_id where t.group_id is not null
) g on true
where not t.deleted and app.is_group_member(g.group_id);

-- ADR-0027, BR-ACC-021: the categories of other members' transactions in the joint accounts the user is
-- a member of, read only (name, default key read in each member's language, icon). Never their tags.
create or replace view app.shared_category as
select c.id, c.user_id, c.type, c.name, c.default_key, c.icon, c.parent_id
from app.category c
where exists (
  select 1 from app.transaction t
  join app.membership m on m.kind = 'account' and m.user_id = app.current_user_id()
   and m.thing_id in (t.account_id, t.source_account_id, t.destination_account_id)
  where t.category_id = c.id)
-- BR-GRP-002: and those of the transactions the user's groups show.
or exists (
  select 1 from app.transaction t
  where t.category_id = c.id and not t.deleted
    and (app.is_group_shared_account(t.account_id) or (t.group_id is not null and app.is_group_member(t.group_id))));
comment on view app.shared_category is 'Categories of the other people''s transactions the current user sees in joint accounts and groups, read only (ADR-0027, BR-GRP-002).';

-- -----------------------------------------------------------------------------
-- 21. Default data of a new user (registration and "delete all data", BR-SET-007)
-- -----------------------------------------------------------------------------
-- Copies the default catalog to the user; existing default entries are kept.
create or replace function app.seed_default_categories(p_user_id uuid)
returns void language plpgsql set search_path = ''
as $$
begin
  insert into app.category (id, user_id, parent_id, type, default_key, nature, icon)
  select gen_random_uuid(), p_user_id, null, d.type, d.key, d.nature, d.icon
  from app.default_category d
  where d.parent_key is null
  on conflict (user_id, default_key) do nothing;

  insert into app.category (id, user_id, parent_id, type, default_key, nature, icon)
  select gen_random_uuid(), p_user_id, p.id, d.type, d.key, d.nature, d.icon
  from app.default_category d
  join app.category p on p.user_id = p_user_id and p.default_key = d.parent_key
  where d.parent_key is not null
  on conflict (user_id, default_key) do nothing;
end $$;

-- Everything a new user starts with: currencies, categories, home cards and notification preferences.
create or replace function app.seed_user_defaults(p_user_id uuid)
returns void language plpgsql set search_path = ''
as $$
declare v_local text;
begin
  select local_currency into v_local from app.app_user where id = p_user_id;
  if v_local is null then
    raise exception 'user % does not exist', p_user_id;
  end if;
  -- DEC-048: local currency and USD.
  insert into app.user_currency (user_id, code)
  select p_user_id, c from unnest(array[v_local, 'USD']) as c
  on conflict do nothing;

  perform app.seed_default_categories(p_user_id);

  -- FR-HOM-003: spending breakdown, latest transactions, upcoming planned payments; periods by default.
  insert into app.home_card (user_id, kind, position)
  values (p_user_id, 'spending_breakdown', 1),
         (p_user_id, 'latest_transactions', 2),
         (p_user_id, 'upcoming_planned_payments', 3)
  on conflict (user_id, kind) do nothing;

  -- BR-NOT-001: every type on.
  insert into app.notification_preference (user_id, type, enabled, remind_at)
  select p_user_id, code, true, default_remind_at from app.notification_type
  on conflict do nothing;
end $$;

-- -----------------------------------------------------------------------------
-- 22. Privileges
-- -----------------------------------------------------------------------------
grant usage on schema app, extensions to yfa_backend, yfa_system;
grant select, insert, update, delete on all tables in schema app to yfa_backend, yfa_system;
grant usage, select on all sequences in schema app to yfa_backend, yfa_system;
revoke all on function app.ensure_domain(text, text, text) from public;
revoke all on function app.set_policy(text, text, text, text, text, text) from public;
grant execute on all functions in schema app to yfa_backend, yfa_system;
revoke execute on function app.ensure_domain(text, text, text) from yfa_backend, yfa_system;
revoke execute on function app.set_policy(text, text, text, text, text, text) from yfa_backend, yfa_system;
-- Social functions (SOC) read other users' public fields with the owner's rights: only the backend,
-- acting for a signed-in user, calls them; the scheduled jobs never do.
revoke execute on function app.is_blocked_between(uuid, uuid), app.is_friend(uuid), app.public_user(uuid),
  app.related_user(uuid), app.search_users(text[], integer, integer), app.username_of(uuid) from yfa_system;
-- Sharing steps that act for any user run only inside other functions (deletions, app.leave), never
-- called directly (ADR-0030).
revoke execute on function app.hand_over(uuid), app.leave_thing(uuid, text, uuid), app.touch_thing(text, uuid)
  from yfa_backend, yfa_system;
revoke execute on function app.orphan_joint_transactions(uuid, uuid), app.forget_account(uuid, uuid),
  app.hand_account_over(uuid, uuid), app.hand_shared_plans_over(uuid, uuid), app.unshare_if_alone(uuid), app.membership_conversation(text, uuid),
  app.end_planned_payments(uuid, uuid), app.hide_from(uuid, uuid[], uuid[]), app.leave_group(uuid, uuid),
  app.linked_counterparty(uuid, uuid), app.account_transactions(uuid), app.chat_after_member_left(uuid, text)
  from yfa_backend, yfa_system;
revoke execute on function app.sees_conversation(uuid, uuid) from yfa_backend;
revoke insert, update, delete on app.currency, app.account_type, app.transaction_type, app.payment_method,
  app.notification_type, app.card_kind, app.icon_catalog, app.default_category, app.exchange_rate from yfa_backend;
-- The jobs keep their own account of what they did (ADR-0043).
revoke all on app.job_run from yfa_backend;
-- Views read other users' rows with the owner's rights, so they are strictly read only.
revoke insert, update, delete, truncate on app.user_directory, app.shared_account, app.shared_transaction,
  app.shared_category from yfa_backend, yfa_system;

-- No access for PUBLIC or for the database roles Supabase's Data API runs as (the schema is not
-- exposed either). These are PostgreSQL roles, not API keys: the backend uses no Data API key.
revoke all on schema app from public;
revoke all on all functions in schema app from public;
do $$
declare r text;
begin
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if exists (select 1 from pg_roles where rolname = r) then
      execute format('revoke all on schema app from %I', r);
      execute format('revoke all on all tables in schema app from %I', r);
      execute format('revoke all on all sequences in schema app from %I', r);
      execute format('revoke all on all functions in schema app from %I', r);
    end if;
  end loop;
end $$;

-- -----------------------------------------------------------------------------
-- 23. Supabase Storage: private bucket for profile photos (ADR-0020)
-- -----------------------------------------------------------------------------
do $$
begin
  if to_regclass('storage.buckets') is not null then
    insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
    values ('profile-photos', 'profile-photos', false, 1048576, array['image/webp'])  -- 1 MB, as the backend (BR-AUT-011)
    on conflict (id) do update
      set public = false, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;
  end if;
end $$;

-- -----------------------------------------------------------------------------
-- 24. Catalog data (inserted or refreshed on every run)
-- -----------------------------------------------------------------------------
insert into app.currency (code, symbol, name_en, name_es, has_rates) values
  ('USD', '$', 'US dollar', 'Dólar estadounidense', true),
  ('COP', '$', 'Colombian peso', 'Peso colombiano', true),
  ('EUR', '€', 'Euro', 'Euro', true),
  ('GBP', '£', 'British pound', 'Libra esterlina', true),
  ('JPY', '¥', 'Japanese yen', 'Yen japonés', true),
  ('CAD', '$', 'Canadian dollar', 'Dólar canadiense', true),
  ('AUD', '$', 'Australian dollar', 'Dólar australiano', true),
  ('NZD', '$', 'New Zealand dollar', 'Dólar neozelandés', true),
  ('CHF', 'CHF', 'Swiss franc', 'Franco suizo', true),
  ('CNY', '¥', 'Chinese yuan', 'Yuan chino', true),
  ('HKD', '$', 'Hong Kong dollar', 'Dólar de Hong Kong', true),
  ('SGD', '$', 'Singapore dollar', 'Dólar de Singapur', true),
  ('MXN', '$', 'Mexican peso', 'Peso mexicano', true),
  ('BRL', 'R$', 'Brazilian real', 'Real brasileño', true),
  ('INR', '₹', 'Indian rupee', 'Rupia india', true),
  ('KRW', '₩', 'South Korean won', 'Won surcoreano', true),
  ('IDR', 'Rp', 'Indonesian rupiah', 'Rupia indonesia', true),
  ('MYR', 'RM', 'Malaysian ringgit', 'Ringgit malayo', true),
  ('PHP', '₱', 'Philippine peso', 'Peso filipino', true),
  ('THB', '฿', 'Thai baht', 'Baht tailandés', true),
  ('ILS', '₪', 'Israeli shekel', 'Séquel israelí', true),
  ('TRY', '₺', 'Turkish lira', 'Lira turca', true),
  ('ZAR', 'R', 'South African rand', 'Rand sudafricano', true),
  ('SEK', 'kr', 'Swedish krona', 'Corona sueca', true),
  ('NOK', 'kr', 'Norwegian krone', 'Corona noruega', true),
  ('DKK', 'kr', 'Danish krone', 'Corona danesa', true),
  ('ISK', 'kr', 'Icelandic krona', 'Corona islandesa', true),
  ('PLN', 'zł', 'Polish zloty', 'Esloti polaco', true),
  ('CZK', 'Kč', 'Czech koruna', 'Corona checa', true),
  ('HUF', 'Ft', 'Hungarian forint', 'Forinto húngaro', true),
  ('RON', 'lei', 'Romanian leu', 'Leu rumano', true)
on conflict (code) do update set symbol = excluded.symbol, name_en = excluded.name_en, name_es = excluded.name_es, has_rates = excluded.has_rates;

insert into app.account_type (code, accepts_income, accepts_expense, is_debt, icon, position) values
  ('general', true, true, false, 'acc_type_general', 1),
  ('cash', true, true, false, 'acc_type_cash', 2),
  ('checking', true, true, false, 'acc_type_checking', 3),
  ('credit_card', false, true, true, 'acc_type_credit_card', 4),
  ('savings', true, true, false, 'acc_type_savings', 5),
  ('bonus', true, true, false, 'acc_type_bonus', 6),
  ('insurance', true, true, false, 'acc_type_insurance', 7),
  ('investment', true, true, false, 'acc_type_investment', 8),
  ('loan', true, true, true, 'acc_type_loan', 9),
  ('mortgage', true, true, true, 'acc_type_mortgage', 10)
on conflict (code) do update set accepts_income = excluded.accepts_income, accepts_expense = excluded.accepts_expense,
  is_debt = excluded.is_debt, icon = excluded.icon, position = excluded.position;

insert into app.transaction_type (code, icon, position) values
  ('income', 'trx_income', 1),
  ('expense', 'trx_expense', 2),
  ('transfer', 'trx_transfer', 3)
on conflict (code) do update set icon = excluded.icon, position = excluded.position;

insert into app.payment_method (code, allowed_for_income, allowed_for_expense, allowed_for_transfer, position) values
  ('cash', true, true, true, 1),
  ('bank_transfer', true, true, true, 2),
  ('debit_card', false, true, false, 3),
  ('credit_card', false, true, false, 4),
  ('mobile_payment', false, true, false, 5),
  ('web_payment', false, true, false, 6)
on conflict (code) do update set allowed_for_income = excluded.allowed_for_income, allowed_for_expense = excluded.allowed_for_expense,
  allowed_for_transfer = excluded.allowed_for_transfer, position = excluded.position;

-- BR-NOT-006: timing of each type. Overdue debts and warranty reminders at 09:00 by default (DEC-152).
insert into app.notification_type (code, icon, position, default_remind_at, timing) values
  ('usage_reminder', 'ntf_usage_reminder', 1, '20:00', 'scheduled'),
  ('weekly_summary', 'ntf_weekly_summary', 2, '09:00', 'scheduled'),
  ('accounts', 'ntf_accounts', 3, null, 'event'),
  ('unsynced', 'ntf_unsynced', 4, null, 'event'),
  ('budgets', 'ntf_budgets', 5, null, 'event'),
  ('planned_payments', 'ntf_planned_payments', 6, '09:00', 'scheduled'),
  ('debts', 'ntf_debts', 7, '09:00', 'scheduled'),
  ('goals', 'ntf_goals', 8, null, 'event'),
  ('sharing', 'ntf_sharing', 9, null, 'event'),
  ('joint_account_activity', 'ntf_joint_account_activity', 10, null, 'event'),
  ('friends', 'ntf_friends', 11, null, 'event'),
  ('warranties', 'ntf_warranties', 12, '09:00', 'scheduled'),
  ('chat', 'ntf_chat', 13, null, 'event')
on conflict (code) do update set icon = excluded.icon, position = excluded.position, default_remind_at = excluded.default_remind_at,
  timing = excluded.timing;

-- BR-NOT-005: users created before reminder times existed get the defaults; event types never keep a time (BR-NOT-006).
update app.notification_preference p set remind_at = null
from app.notification_type t
where p.type = t.code and p.remind_at is not null and t.timing = 'event';
update app.notification_preference p set remind_at = t.default_remind_at
from app.notification_type t
where p.type = t.code and p.remind_at is null and t.default_remind_at is not null;

insert into app.card_kind (code, has_period, position) values
  ('spending_breakdown', true, 1),
  ('latest_transactions', false, 2),
  ('upcoming_planned_payments', true, 3),
  ('balance_trend', true, 4),
  ('balance_by_account', false, 5),
  ('balance_by_currency', false, 6),
  ('planned_by_category', true, 7),
  ('planned_timeline', true, 8),
  ('balance_forecast', true, 9),
  ('cash_flow', true, 10),
  ('cash_flow_trend', true, 11),
  ('period_comparison', true, 12),
  ('spending_by_category', true, 13),
  ('spending_by_nature', true, 14),
  ('credit_utilization', false, 15),
  ('utilization_by_card', true, 16),
  ('debt_to_income', false, 17),  -- DEC-154
  ('recurring_debt_payments', true, 18),
  ('money_flow', true, 19),
  ('income_expense_ledger', true, 20),
  ('assets', true, 21),
  ('income_by_source', true, 22),  -- DEC-233
  ('small_expenses', true, 23)  -- DEC-237
on conflict (code) do update set has_period = excluded.has_period, position = excluded.position;

-- 259 icon keys; each also has a feminine resource named <key>_feminine (BR-XCT-015).
insert into app.icon_catalog (key, icon_group, theme) values
  ('cat_food_food_drinks', 'category', 'food'),
  ('cat_food_groceries', 'category', 'food'),
  ('cat_food_restaurant', 'category', 'food'),
  ('cat_food_fast_food', 'category', 'food'),
  ('cat_food_coffee', 'category', 'food'),
  ('cat_food_bar', 'category', 'food'),
  ('cat_food_bakery', 'category', 'food'),
  ('cat_food_fruit', 'category', 'food'),
  ('cat_food_dessert', 'category', 'food'),
  ('cat_food_delivery', 'category', 'food'),
  ('cat_shopping_shopping_bag', 'category', 'shopping'),
  ('cat_shopping_clothes', 'category', 'shopping'),
  ('cat_shopping_shoes', 'category', 'shopping'),
  ('cat_shopping_jewelry', 'category', 'shopping'),
  ('cat_shopping_electronics', 'category', 'shopping'),
  ('cat_shopping_home_garden', 'category', 'shopping'),
  ('cat_shopping_stationery', 'category', 'shopping'),
  ('cat_shopping_tools', 'category', 'shopping'),
  ('cat_shopping_gift', 'category', 'shopping'),
  ('cat_shopping_beauty', 'category', 'shopping'),
  ('cat_shopping_cosmetics', 'category', 'shopping'),
  ('cat_shopping_kids_toys', 'category', 'shopping'),
  ('cat_home_house', 'category', 'home'),
  ('cat_home_rent', 'category', 'home'),
  ('cat_home_electricity', 'category', 'home'),
  ('cat_home_water', 'category', 'home'),
  ('cat_home_gas', 'category', 'home'),
  ('cat_home_maintenance', 'category', 'home'),
  ('cat_home_cleaning', 'category', 'home'),
  ('cat_home_furniture', 'category', 'home'),
  ('cat_home_property_insurance', 'category', 'home'),
  ('cat_home_services', 'category', 'home'),
  ('cat_transport_bus', 'category', 'transport'),
  ('cat_transport_train', 'category', 'transport'),
  ('cat_transport_taxi', 'category', 'transport'),
  ('cat_transport_plane', 'category', 'transport'),
  ('cat_transport_bicycle', 'category', 'transport'),
  ('cat_transport_business_trip', 'category', 'transport'),
  ('cat_transport_scooter', 'category', 'transport'),
  ('cat_transport_ticket', 'category', 'transport'),
  ('cat_vehicle_car', 'category', 'vehicle'),
  ('cat_vehicle_fuel', 'category', 'vehicle'),
  ('cat_vehicle_parking', 'category', 'vehicle'),
  ('cat_vehicle_car_rental', 'category', 'vehicle'),
  ('cat_vehicle_leasing', 'category', 'vehicle'),
  ('cat_vehicle_car_repair', 'category', 'vehicle'),
  ('cat_vehicle_car_insurance', 'category', 'vehicle'),
  ('cat_vehicle_motorcycle', 'category', 'vehicle'),
  ('cat_health_health', 'category', 'health'),
  ('cat_health_pharmacy', 'category', 'health'),
  ('cat_health_doctor', 'category', 'health'),
  ('cat_health_dentist', 'category', 'health'),
  ('cat_health_hospital', 'category', 'health'),
  ('cat_health_wellness', 'category', 'health'),
  ('cat_health_fitness', 'category', 'health'),
  ('cat_health_spa', 'category', 'health'),
  ('cat_health_glasses', 'category', 'health'),
  ('cat_health_therapy', 'category', 'health'),
  ('cat_leisure_entertainment', 'category', 'leisure'),
  ('cat_leisure_movies', 'category', 'leisure'),
  ('cat_leisure_music', 'category', 'leisure'),
  ('cat_leisure_streaming', 'category', 'leisure'),
  ('cat_leisure_games', 'category', 'leisure'),
  ('cat_leisure_books', 'category', 'leisure'),
  ('cat_leisure_sports_event', 'category', 'leisure'),
  ('cat_leisure_concert', 'category', 'leisure'),
  ('cat_leisure_hobbies', 'category', 'leisure'),
  ('cat_leisure_lottery', 'category', 'leisure'),
  ('cat_leisure_alcohol', 'category', 'leisure'),
  ('cat_leisure_smoking', 'category', 'leisure'),
  ('cat_education_education', 'category', 'education'),
  ('cat_education_school', 'category', 'education'),
  ('cat_education_university', 'category', 'education'),
  ('cat_education_course', 'category', 'education'),
  ('cat_education_language', 'category', 'education'),
  ('cat_education_study_books', 'category', 'education'),
  ('cat_education_notebook', 'category', 'education'),
  ('cat_education_graduation', 'category', 'education'),
  ('cat_communication_communication', 'category', 'communication'),
  ('cat_communication_internet', 'category', 'communication'),
  ('cat_communication_phone', 'category', 'communication'),
  ('cat_communication_mobile', 'category', 'communication'),
  ('cat_communication_postal', 'category', 'communication'),
  ('cat_communication_software', 'category', 'communication'),
  ('cat_communication_computer', 'category', 'communication'),
  ('cat_communication_subscription', 'category', 'communication'),
  ('cat_finance_finance', 'category', 'finance'),
  ('cat_finance_bank', 'category', 'finance'),
  ('cat_finance_fees', 'category', 'finance'),
  ('cat_finance_taxes', 'category', 'finance'),
  ('cat_finance_fines', 'category', 'finance'),
  ('cat_finance_alimony', 'category', 'finance'),
  ('cat_finance_loan_interest', 'category', 'finance'),
  ('cat_finance_insurance', 'category', 'finance'),
  ('cat_finance_advisory', 'category', 'finance'),
  ('cat_finance_savings', 'category', 'finance'),
  ('cat_finance_investment', 'category', 'finance'),
  ('cat_finance_real_estate', 'category', 'finance'),
  ('cat_finance_collections', 'category', 'finance'),
  ('cat_finance_stocks', 'category', 'finance'),
  ('cat_finance_chattels', 'category', 'finance'),
  ('cat_family_family', 'category', 'family'),
  ('cat_family_baby', 'category', 'family'),
  ('cat_family_kids', 'category', 'family'),
  ('cat_family_pets', 'category', 'family'),
  ('cat_family_pet_food', 'category', 'family'),
  ('cat_family_vet', 'category', 'family'),
  ('cat_family_charity', 'category', 'family'),
  ('cat_family_celebration', 'category', 'family'),
  ('cat_travel_travel', 'category', 'travel'),
  ('cat_travel_hotel', 'category', 'travel'),
  ('cat_travel_holidays', 'category', 'travel'),
  ('cat_travel_beach', 'category', 'travel'),
  ('cat_travel_mountain', 'category', 'travel'),
  ('cat_travel_luggage', 'category', 'travel'),
  ('cat_travel_passport', 'category', 'travel'),
  ('cat_travel_camping', 'category', 'travel'),
  ('cat_religion_religion', 'category', 'religion'),
  ('cat_religion_tithe', 'category', 'religion'),
  ('cat_religion_offering', 'category', 'religion'),
  ('cat_religion_vow', 'category', 'religion'),
  ('cat_religion_church_event', 'category', 'religion'),
  ('cat_religion_candle', 'category', 'religion'),
  ('cat_income_income', 'category', 'income'),
  ('cat_income_salary', 'category', 'income'),
  ('cat_income_invoice', 'category', 'income'),
  ('cat_income_bonus', 'category', 'income'),
  ('cat_income_voucher', 'category', 'income'),
  ('cat_income_grant', 'category', 'income'),
  ('cat_income_rental_income', 'category', 'income'),
  ('cat_income_interest_dividends', 'category', 'income'),
  ('cat_income_refund', 'category', 'income'),
  ('cat_income_gift_received', 'category', 'income'),
  ('cat_income_sale', 'category', 'income'),
  ('cat_income_lottery_win', 'category', 'income'),
  ('cat_other_other', 'category', 'other'),
  ('cat_other_star', 'category', 'other'),
  ('cat_other_heart', 'category', 'other'),
  ('cat_other_tag', 'category', 'other'),
  ('cat_other_question', 'category', 'other'),
  ('cat_other_box', 'category', 'other'),
  ('acc_type_general', 'account_type', null),
  ('acc_type_cash', 'account_type', null),
  ('acc_type_checking', 'account_type', null),
  ('acc_type_credit_card', 'account_type', null),
  ('acc_type_savings', 'account_type', null),
  ('acc_type_bonus', 'account_type', null),
  ('acc_type_insurance', 'account_type', null),
  ('acc_type_investment', 'account_type', null),
  ('acc_type_loan', 'account_type', null),
  ('acc_type_mortgage', 'account_type', null),
  ('trx_income', 'transaction_type', null),
  ('trx_expense', 'transaction_type', null),
  ('trx_transfer', 'transaction_type', null),
  ('trx_cash_advance', 'transaction_type', null),
  ('nav_home', 'navigation', null),
  ('nav_accounts', 'navigation', null),
  ('nav_debts', 'navigation', null),
  ('nav_records', 'navigation', null),
  ('nav_statistics', 'navigation', null),
  ('nav_balance', 'navigation', null),
  ('nav_outlook', 'navigation', null),
  ('nav_cash_flow', 'navigation', null),
  ('nav_spending', 'navigation', null),
  ('nav_credit', 'navigation', null),
  ('nav_reports', 'navigation', null),
  ('nav_assets', 'navigation', null),
  ('nav_planned_payments', 'navigation', null),
  ('nav_budgets', 'navigation', null),
  ('nav_goals', 'navigation', null),
  ('nav_shopping_lists', 'navigation', null),
  ('nav_warranties', 'navigation', null),
  ('nav_group_sharing', 'navigation', null),
  ('nav_settings', 'navigation', null),
  ('nav_appearance', 'navigation', null),
  ('nav_theme', 'navigation', null),
  ('nav_hide_amounts', 'navigation', null),
  ('nav_notifications', 'navigation', null),
  ('nav_profile', 'navigation', null),
  ('ntf_usage_reminder', 'notification_type', null),
  ('ntf_weekly_summary', 'notification_type', null),
  ('ntf_accounts', 'notification_type', null),
  ('ntf_unsynced', 'notification_type', null),
  ('ntf_budgets', 'notification_type', null),
  ('ntf_planned_payments', 'notification_type', null),
  ('ntf_debts', 'notification_type', null),
  ('ntf_goals', 'notification_type', null),
  ('ntf_sharing', 'notification_type', null),
  ('ntf_joint_account_activity', 'notification_type', null),
  ('ntf_friends', 'notification_type', null),
  ('ntf_warranties', 'notification_type', null),
  ('ntf_chat', 'notification_type', null),
  ('act_add', 'action', null),
  ('act_edit', 'action', null),
  ('act_delete', 'action', null),
  ('act_save', 'action', null),
  ('act_cancel', 'action', null),
  ('act_confirm', 'action', null),
  ('act_close', 'action', null),
  ('act_back', 'action', null),
  ('act_search', 'action', null),
  ('act_filter', 'action', null),
  ('act_sort', 'action', null),
  ('act_share', 'action', null),
  ('act_calendar', 'action', null),
  ('act_clock', 'action', null),
  ('act_calculator', 'action', null),
  ('act_camera', 'action', null),
  ('act_gallery', 'action', null),
  ('act_more', 'action', null),
  ('act_expand', 'action', null),
  ('act_collapse', 'action', null),
  ('act_help', 'action', null),
  ('act_info', 'action', null),
  ('act_lock', 'action', null),
  ('act_unlock', 'action', null),
  ('act_fingerprint', 'action', null),
  ('act_show', 'action', null),
  ('act_hide', 'action', null),
  ('act_sync', 'action', null),
  ('act_logout', 'action', null),
  ('act_language', 'action', null),
  ('act_currency', 'action', null),
  ('act_color', 'action', null),
  ('act_icon_choice', 'action', null),
  ('act_tag', 'action', null),
  ('act_note', 'action', null),
  ('act_repeat', 'action', null),
  ('act_copy', 'action', null),
  ('act_check', 'action', null),
  ('act_invite', 'action', null),
  ('act_menu', 'action', null),
  ('sts_success', 'status', null),
  ('sts_warning', 'status', null),
  ('sts_error', 'status', null),
  ('sts_info', 'status', null),
  ('sts_pending_upload', 'status', null),
  ('sts_offline', 'status', null),
  ('sts_synced', 'status', null),
  ('avatar_fox', 'profile', null),
  ('avatar_cat', 'profile', null),
  ('avatar_dog', 'profile', null),
  ('avatar_owl', 'profile', null),
  ('avatar_panda', 'profile', null),
  ('avatar_rabbit', 'profile', null),
  ('avatar_bear', 'profile', null),
  ('avatar_koala', 'profile', null),
  ('avatar_lion', 'profile', null),
  ('avatar_tiger', 'profile', null),
  ('avatar_penguin', 'profile', null),
  ('avatar_turtle', 'profile', null),
  ('avatar_hummingbird', 'profile', null),
  ('avatar_butterfly', 'profile', null),
  ('avatar_dolphin', 'profile', null),
  ('avatar_whale', 'profile', null),
  ('avatar_elephant', 'profile', null),
  ('avatar_giraffe', 'profile', null),
  ('avatar_monkey', 'profile', null),
  ('avatar_frog', 'profile', null),
  ('avatar_bee', 'profile', null),
  ('avatar_hedgehog', 'profile', null),
  ('avatar_deer', 'profile', null),
  ('avatar_parrot', 'profile', null)
on conflict (key) do update set icon_group = excluded.icon_group, theme = excluded.theme;

-- Default categories: 11 categories and 74 subcategories.
insert into app.default_category (key, parent_key, type, nature, icon, name_en, name_es, position) values
  ('food_drinks', null, 'expense', 'need', 'cat_food_food_drinks', 'Food & drinks', 'Comida y bebidas', 1),
  ('food_drinks_bar_cafe', 'food_drinks', 'expense', 'want', 'cat_food_coffee', 'Bar, café', 'Bar, cafetería', 2),
  ('food_drinks_groceries', 'food_drinks', 'expense', 'need', 'cat_food_groceries', 'Groceries', 'Comestibles', 3),
  ('food_drinks_restaurant', 'food_drinks', 'expense', 'want', 'cat_food_restaurant', 'Restaurant, fast food', 'Restaurante, comida rápida', 4),
  ('shopping', null, 'expense', 'want', 'cat_shopping_shopping_bag', 'Shopping', 'Compras', 5),
  ('shopping_pharmacy', 'shopping', 'expense', 'need', 'cat_health_pharmacy', 'Pharmacy, drugstore', 'Droguería, farmacia', 6),
  ('shopping_electronics', 'shopping', 'expense', 'want', 'cat_shopping_electronics', 'Electronics, accessories', 'Electrónica, accesorios', 7),
  ('shopping_home_garden', 'shopping', 'expense', 'want', 'cat_shopping_home_garden', 'Home, garden', 'Hogar, jardín', 8),
  ('shopping_jewelry', 'shopping', 'expense', 'want', 'cat_shopping_jewelry', 'Jewelry, accessories', 'Joyería, accesorios', 9),
  ('shopping_pets', 'shopping', 'expense', 'need', 'cat_family_pets', 'Pets, animals', 'Mascotas, animales', 10),
  ('shopping_kids', 'shopping', 'expense', 'need', 'cat_shopping_kids_toys', 'Kids', 'Niños', 11),
  ('shopping_stationery', 'shopping', 'expense', 'want', 'cat_shopping_stationery', 'Stationery, tools', 'Papelería, herramientas', 12),
  ('shopping_gifts', 'shopping', 'expense', 'want', 'cat_shopping_gift', 'Gifts, joy', 'Regalos, alegrías', 13),
  ('shopping_clothes', 'shopping', 'expense', 'want', 'cat_shopping_clothes', 'Clothes & shoes', 'Ropa y calzado', 14),
  ('shopping_health_beauty', 'shopping', 'expense', 'need', 'cat_shopping_beauty', 'Health & beauty', 'Salud y belleza', 15),
  ('shopping_free_time', 'shopping', 'expense', 'want', 'cat_leisure_hobbies', 'Free time', 'Tiempo libre', 16),
  ('housing', null, 'expense', 'must', 'cat_home_house', 'Housing', 'Vivienda', 17),
  ('housing_rent', 'housing', 'expense', 'must', 'cat_home_rent', 'Rent', 'Alquiler', 18),
  ('housing_energy', 'housing', 'expense', 'must', 'cat_home_electricity', 'Energy, utilities', 'Energía, servicios públicos', 19),
  ('housing_mortgage', 'housing', 'expense', 'must', 'cat_finance_real_estate', 'Mortgage', 'Hipoteca', 20),
  ('housing_maintenance', 'housing', 'expense', 'need', 'cat_home_maintenance', 'Maintenance, repairs', 'Mantenimiento, reparaciones', 21),
  ('housing_property_insurance', 'housing', 'expense', 'must', 'cat_home_property_insurance', 'Property insurance', 'Seguro de propiedad', 22),
  ('housing_services', 'housing', 'expense', 'need', 'cat_home_services', 'Services', 'Servicios', 23),
  ('transportation', null, 'expense', 'need', 'cat_transport_bus', 'Transportation', 'Transporte', 24),
  ('transportation_flights', 'transportation', 'expense', 'want', 'cat_transport_plane', 'Flights (long distance)', 'Vuelos (larga distancia)', 25),
  ('transportation_taxi', 'transportation', 'expense', 'want', 'cat_transport_taxi', 'Taxi', 'Taxi', 26),
  ('transportation_public_transport', 'transportation', 'expense', 'need', 'cat_transport_train', 'Public transport', 'Transporte público', 27),
  ('transportation_business_trips', 'transportation', 'expense', 'need', 'cat_transport_business_trip', 'Business trips', 'Viajes de negocios', 28),
  ('vehicle', null, 'expense', 'need', 'cat_vehicle_car', 'Vehicle', 'Vehículo', 29),
  ('vehicle_rentals', 'vehicle', 'expense', 'want', 'cat_vehicle_car_rental', 'Rentals', 'Alquileres', 30),
  ('vehicle_fuel', 'vehicle', 'expense', 'need', 'cat_vehicle_fuel', 'Fuel', 'Combustible', 31),
  ('vehicle_parking', 'vehicle', 'expense', 'need', 'cat_vehicle_parking', 'Parking', 'Estacionamiento', 32),
  ('vehicle_leasing', 'vehicle', 'expense', 'must', 'cat_vehicle_leasing', 'Leasing', 'Leasing', 33),
  ('vehicle_maintenance', 'vehicle', 'expense', 'need', 'cat_vehicle_car_repair', 'Vehicle maintenance', 'Mantenimiento de vehículos', 34),
  ('vehicle_insurance', 'vehicle', 'expense', 'must', 'cat_vehicle_car_insurance', 'Vehicle insurance', 'Seguro de vehículo', 35),
  ('life_entertainment', null, 'expense', 'want', 'cat_leisure_entertainment', 'Life & entertainment', 'Vida y entretenimiento', 36),
  ('life_entertainment_alcohol_tobacco', 'life_entertainment', 'expense', 'want', 'cat_leisure_alcohol', 'Alcohol, tobacco', 'Alcohol, tabaco', 37),
  ('life_entertainment_wellness_beauty', 'life_entertainment', 'expense', 'want', 'cat_health_spa', 'Wellness, beauty', 'Bienestar, belleza', 38),
  ('life_entertainment_charity', 'life_entertainment', 'expense', 'want', 'cat_family_charity', 'Charity, donations', 'Caridad, donaciones', 39),
  ('life_entertainment_health_care', 'life_entertainment', 'expense', 'need', 'cat_health_doctor', 'Health care, doctor', 'Cuidado de salud, doctor', 40),
  ('life_entertainment_culture_sport_events', 'life_entertainment', 'expense', 'want', 'cat_leisure_sports_event', 'Culture, sport events', 'Cultura, eventos deportivos', 41),
  ('life_entertainment_active_sport', 'life_entertainment', 'expense', 'want', 'cat_health_fitness', 'Active sport, fitness', 'Deporte activo, fitness', 42),
  ('life_entertainment_education', 'life_entertainment', 'expense', 'need', 'cat_education_education', 'Education, development', 'Educación, desarrollo', 43),
  ('life_entertainment_life_events', 'life_entertainment', 'expense', 'want', 'cat_family_celebration', 'Life events', 'Eventos de la vida', 44),
  ('life_entertainment_books_subscriptions', 'life_entertainment', 'expense', 'want', 'cat_leisure_books', 'Books, audio, subscriptions', 'Libros, audio, suscripciones', 45),
  ('life_entertainment_lottery', 'life_entertainment', 'expense', 'want', 'cat_leisure_lottery', 'Lottery, gambling', 'Lotería, apuestas', 46),
  ('life_entertainment_hobbies', 'life_entertainment', 'expense', 'want', 'cat_leisure_games', 'Hobbies', 'Pasatiempos', 47),
  ('life_entertainment_tv_streaming', 'life_entertainment', 'expense', 'want', 'cat_leisure_streaming', 'TV, streaming', 'TV, streaming', 48),
  ('life_entertainment_holidays', 'life_entertainment', 'expense', 'want', 'cat_travel_holidays', 'Holidays, trips, hotels', 'Vacaciones, viajes, hoteles', 49),
  ('religion', null, 'expense', 'none', 'cat_religion_religion', 'Religion', 'Religión', 50),
  ('religion_tithes', 'religion', 'expense', 'none', 'cat_religion_tithe', 'Tithes', 'Diezmos', 51),
  ('religion_offerings', 'religion', 'expense', 'none', 'cat_religion_offering', 'Offerings', 'Ofrendas', 52),
  ('religion_vows', 'religion', 'expense', 'none', 'cat_religion_vow', 'Vows', 'Votos', 53),
  ('religion_events', 'religion', 'expense', 'none', 'cat_religion_church_event', 'Events', 'Eventos', 54),
  ('communication', null, 'expense', 'need', 'cat_communication_communication', 'Communication, PC', 'Comunicación, PC', 55),
  ('communication_internet', 'communication', 'expense', 'need', 'cat_communication_internet', 'Internet', 'Internet', 56),
  ('communication_postal', 'communication', 'expense', 'need', 'cat_communication_postal', 'Postal services', 'Servicios postales', 57),
  ('communication_software', 'communication', 'expense', 'want', 'cat_communication_software', 'Software, apps, games', 'Software, apps, juegos', 58),
  ('communication_phone', 'communication', 'expense', 'need', 'cat_communication_mobile', 'Phone, mobile', 'Teléfono, móvil', 59),
  ('financial_expenses', null, 'expense', 'must', 'cat_finance_finance', 'Financial expenses', 'Gastos financieros', 60),
  ('financial_expenses_advisory', 'financial_expenses', 'expense', 'need', 'cat_finance_advisory', 'Advisory', 'Asesoramiento', 61),
  ('financial_expenses_fees', 'financial_expenses', 'expense', 'must', 'cat_finance_fees', 'Charges, fees', 'Cargos, comisiones', 62),
  ('financial_expenses_taxes', 'financial_expenses', 'expense', 'must', 'cat_finance_taxes', 'Taxes', 'Impuestos', 63),
  ('financial_expenses_fines', 'financial_expenses', 'expense', 'must', 'cat_finance_fines', 'Fines', 'Multas', 64),
  ('financial_expenses_alimony', 'financial_expenses', 'expense', 'must', 'cat_finance_alimony', 'Alimony', 'Pensión alimenticia', 65),
  ('financial_expenses_loans_interest', 'financial_expenses', 'expense', 'must', 'cat_finance_loan_interest', 'Loans, interest', 'Préstamos, intereses', 66),
  ('financial_expenses_insurance', 'financial_expenses', 'expense', 'must', 'cat_finance_insurance', 'Insurance', 'Seguros', 67),
  ('investments', null, 'expense', 'none', 'cat_finance_investment', 'Investments', 'Inversiones', 68),
  ('investments_savings', 'investments', 'expense', 'none', 'cat_finance_savings', 'Savings', 'Ahorros', 69),
  ('investments_real_estate', 'investments', 'expense', 'none', 'cat_finance_real_estate', 'Real estate', 'Bienes raíces', 70),
  ('investments_collections', 'investments', 'expense', 'none', 'cat_finance_collections', 'Collections', 'Colecciones', 71),
  ('investments_financial', 'investments', 'expense', 'none', 'cat_finance_stocks', 'Financial investments', 'Inversiones financieras', 72),
  ('investments_vehicles_chattels', 'investments', 'expense', 'none', 'cat_finance_chattels', 'Vehicles, chattels', 'Vehículos, bienes muebles', 73),
  ('income', null, 'income', 'none', 'cat_income_income', 'Income', 'Ingresos', 74),
  ('income_vouchers', 'income', 'income', 'none', 'cat_income_voucher', 'Checks, coupons, vouchers', 'Cheques, cupones, vales', 75),
  ('income_grants', 'income', 'income', 'none', 'cat_income_grant', 'Dues and grants', 'Cuotas y subvenciones', 76),
  ('income_rental_income', 'income', 'income', 'none', 'cat_income_rental_income', 'Rental income', 'Ingresos por alquiler', 77),
  ('income_interest_dividends', 'income', 'income', 'none', 'cat_income_interest_dividends', 'Interest, dividends', 'Intereses, dividendos', 78),
  ('income_lottery', 'income', 'income', 'none', 'cat_income_lottery_win', 'Lottery, gambling', 'Lotería, apuestas', 79),
  ('income_alimony', 'income', 'income', 'none', 'cat_finance_alimony', 'Alimony', 'Pensión alimenticia', 80),
  ('income_loans_rental', 'income', 'income', 'none', 'cat_finance_bank', 'Loans, rental', 'Préstamos, alquiler', 81),
  ('income_refunds', 'income', 'income', 'none', 'cat_income_refund', 'Refunds (tax, purchases)', 'Reembolsos', 82),
  ('income_gifts', 'income', 'income', 'none', 'cat_income_gift_received', 'Gifts', 'Regalos', 83),
  ('income_salary', 'income', 'income', 'none', 'cat_income_salary', 'Salary, invoices', 'Salario, facturas', 84),
  ('income_sale', 'income', 'income', 'none', 'cat_income_sale', 'Sale', 'Venta', 85)
on conflict (key) do update set parent_key = excluded.parent_key, type = excluded.type, nature = excluded.nature,
  icon = excluded.icon, name_en = excluded.name_en, name_es = excluded.name_es, position = excluded.position;

commit;
