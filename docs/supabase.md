# Supabase

What the shared spaces need to reach another phone: a free Supabase project of the owner's own.
Without one the app builds and works as before, and a space stays on the phone it was made on.

## What it holds

Sealed records, and who may ask for them. Names, amounts, dates and categories are encrypted on
the phone, and the keys never leave the phones of a space's members except sealed for another one.
Supabase can see how many people a space has, when their phones write, and how large it is.

## Create the project

1. Sign in at <https://supabase.com/dashboard> and create a project on the **Free** plan, in a
   European region. Let it generate the database password, and keep that password in a password
   manager: Cents never asks for it.
2. **SQL Editor → New query.** Paste each file of [`supabase/migrations`](../supabase/migrations)
   and press *Run*, **one at a time and in the order of their names**:
   1. `20261101000000_shared_spaces.sql`
   2. `20261101010000_shared_recovery.sql`
   3. `20261101020000_private_views.sql`

   Each one says *Success*. They are for a new project: do not run one twice.
3. **Authentication → Sign In / Providers → Allow anonymous sign-ins: on.** Save. Nobody has to
   give an email. Leave email sign-ups and every other provider off.
4. **Leave CAPTCHA protection off.** The app has no way to answer one, and every phone would be
   refused. What limits abuse is Supabase's own limit on anonymous sign-ins per address and hour,
   and the limits in the SQL: twenty wrong codes an hour, invitations that expire in a day.
5. **Project Settings → API Keys**: copy the **publishable** key, `sb_publishable_…`. The project
   reference is the twenty letters in the dashboard's address, `…/project/<reference>`.

> Never copy the **secret** key, the `service_role` key or the database password into the app, the
> repository, a chat or a screenshot. They skip every check the SQL makes. If one leaks, replace it
> in the dashboard at once.

## Point the app at it

In `local.properties`, at the root of the repository, which git ignores:

```properties
cents.supabase.project=<project-reference>
cents.supabase.publishable=<publishable-key>
```

Build again and install **the same build on both phones**. The build stops with an error if either
value does not look like what it should be.

To go back to a build that shares nothing, delete both lines.

## The free plan

Read on 2026-12-22, and worth checking on <https://supabase.com/pricing>:

| Limit | What it means here |
|---|---|
| 500 MB of database | A record is well under 1 KB, so hundreds of thousands of them |
| 5 GB of traffic a month | Phones fetch only what changed, and only while the app is open or every few hours |
| Paused after 7 days without use | Sharing stops until *Restore* is pressed in the dashboard. Nothing on a phone is lost: changes wait there and are sent afterwards |
| No backups | The phones are the copy. A backup from Settings includes the shared spaces |

Nothing here starts a paid plan, and the free one stops rather than charging.

## Test it on this machine

`supabase/local/run.sh` starts real PostgreSQL, GoTrue and PostgREST without Docker, applies the
migrations, runs `supabase/tests` and serves the result.

1. Install PostgreSQL 15 or later and Node.
2. Put the `postgrest` binary from <https://github.com/PostgREST/postgrest/releases> and the `auth`
   binary, with its `migrations` folder, from <https://github.com/supabase/auth/releases> in one
   folder.
3. Run it, and then the tests that need it:

```bash
SB_BIN=/path/to/binaries supabase/local/run.sh           # keeps serving
SB_BIN=/path/to/binaries supabase/local/run.sh --check   # only the SQL tests
CENTS_STACK=http://127.0.0.1:55420 ./gradlew testDebugUnitTest --tests '*SupabaseStackTest'
```

Without `CENTS_STACK` those tests are skipped, as they are in CI.
