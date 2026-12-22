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

## 2. Where things stand (2026-12-22)

- **`main`** is at Room v15, with the investments rebuilt (#167). PRD phases 1 to 5 are built, and
  phase 6 as far as it is wanted. What the app does is in [`README.md`](README.md#what-it-does).
- **Shared finances are built on `feat/shared-finances`, draft PR #180, and not merged** (D41, Room
  v16 and v17): split categories, savings pots, group limits, shared spaces, joint accounts with
  capture, read-only personal sharing, and the encrypted service behind them. The map of the code is
  in [`docs/shared-finances.md`](docs/shared-finances.md#where-it-is-built).
- **It has never run on a phone.** The JVM tests pass, six of them with two and three installs
  against a local Supabase; no hosted project exists yet, and Keystore, the camera, notifications
  and background work have only been compiled.

## 3. Next, in order

1. **Try #180 on two phones** with the free project: sections S1 to S8 of
   [`docs/device-check.md`](docs/device-check.md). Fix what turns up, then take the PR out of draft.
2. **A variable bill knows who it is paid to** (D39), backlog item 22, on **Room v18**.
3. **Whatever the owner finds on the phone** (`FEEDBACK.md`).
4. **Regenerate the Baseline Profile** (`docs/testing.md`): Home, the movements list, the category
   sheet, the navigation and the investments have changed since it was recorded.
5. **Then, from the backlog's *Requested, not yet placed*:** the savings card on Reports, deleting
   one Drive backup, resizable Reports cards.

## 4. Waiting on the owner

- **The Supabase project**, which only they can create: [`docs/supabase.md`](docs/supabase.md), about
  ten minutes. No key goes through a chat.
- **Two phones for S1 to S8**, and then the decision to merge #180 and close #173 to #178.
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
