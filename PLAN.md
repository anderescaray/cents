# Plan

Where Cents stands, what comes next, and what is waiting on the owner. **This file is rewritten,
not added to:** each session replaces §2 to §4 with what is true when it stops, and deletes what
no longer is. What happened, and when, is in `git log` and the PR descriptions. The rules for
every document are in [`CLAUDE.md` §8](CLAUDE.md#8-documentation).

## 1. Starting a session

```powershell
git status                                         # anything half-finished?
gh pr list                                         # anything open waiting on review?
git checkout main; git pull --ff-only              # start from what is merged
./gradlew spotlessCheck detekt testDebugUnitTest   # green before touching anything
```

Then read these, in this order, before writing any code:

1. **[`FEEDBACK.md`](FEEDBACK.md)**: anything under *Open* outranks everything below. Fix it,
   then move it to *Fixed* with the date and what was done.
2. **[`DECISIONS.md`](DECISIONS.md)**: an answer given since the last session is an instruction.
   Act on it, then move it to *Answered*.
3. **§2 to §4 below**, then the backlog,
   [`docs/next-improvements.md`](docs/next-improvements.md), when choosing what to build.

## 2. Where things stand (2026-12-26)

- **`main`** is at Room v17. PRD phases 1 to 5 are built, and phase 6 as far as it is wanted. What
  the app does is in [`README.md`](README.md#what-it-does).
- **Shared finances are merged** (#180, D41), and #187 rebuilt their screens with the owner trying
  them on the phone. The map of the code is in
  [`docs/shared-finances.md`](docs/shared-finances.md#where-it-is-built).
- **Sharing between two phones has not been tried**, nor scanning an invitation or a joint account
  captured from the bank on a real phone.
- **#186 is open** (gear icon for a space's settings, People balances). It was written before #187
  and touches the same screens.

## 3. Next, in order

1. **Install `main` on the owner's phone.** The last build there is #187 without its final fixes.
2. **Settle #186**: rebase what is still wanted onto the new screens, or close it.
3. **Try sharing on two phones**: sections S1 to S8 of [`docs/device-check.md`](docs/device-check.md).
4. **A variable bill knows who it is paid to** (D39), backlog item 22, on **Room v18**.
5. **Unit tests pass only without the Supabase keys** in `local.properties`, as in CI: with them the
   application schedules the sync at start, before WorkManager is ready in a test. Fix it, or keep
   taking the keys out to run them.
6. **Regenerate the Baseline Profile** (`docs/testing.md`): Home, the movements list, the category
   sheet, the navigation, Shared and the investments have changed since it was recorded.
7. **Then, from the backlog's *Requested, not yet placed*:** the savings card on Reports, deleting
   one Drive backup, resizable Reports cards.

## 4. Waiting on the owner

- **Whether #186 is still wanted.**
- **Two phones for S1 to S8**, and then closing #173 to #178.
- **Checks on the phone from before:** H5, H7, H8, C1, R3, G1, G2 and X2 for items 15 to 19, A4 and
  M2 for items 13 and 14 (`docs/device-check.md`), and the steps in #163, #164 and #167.
- **One reading to confirm, on #163:** Reports has no filters button, so the button placed beside
  Settings there is Customize.
- **Branches** that are merged or superseded and can be deleted when the owner says so.
- **Always the owner's:** using the app to judge whether it feels right; anything needing a
  device setting, an unlock or a permission dialog; and reviewing and merging every PR. The agent
  may install, launch, read logcat and take screenshots, and nothing more on the phone.

## 5. How work passes between owner and agent

Two files, one direction each:

- **[`FEEDBACK.md`](FEEDBACK.md), owner → agent:** what the owner found on the phone. The agent
  can build and install, but cannot use the app, so this is the only way "this is wrong" reaches
  it.
- **[`DECISIONS.md`](DECISIONS.md), agent → owner:** questions only the owner can settle.

When a choice would change the app rather than the code, the agent does not guess and does not
stop. It writes the question in `DECISIONS.md` with a **default**, builds everything the answer
does not touch, and says in its handoff that the question is waiting. The owner answers on the
`**Answer:**` line, in any form; "A" is enough. Until then, the default is what the app does. An
answer that shapes the architecture becomes an ADR in [`docs/decisions/`](docs/decisions/).
