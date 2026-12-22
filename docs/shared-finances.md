# Shared finances

This specification defines the target behavior for optional sharing in Cents. The roadmap tracks implementation and verification separately. Personal use must keep working on an unconfigured, offline installation. Sharing changes the single-user scope of the [original product brief](PRD.md) only for users who opt in.

## What belongs where

| Scope | Who can see it | What it measures |
| --- | --- | --- |
| Personal | The owner and explicitly authorized readers | Individual balances, cash flows, categories and investments |
| Space without accounts | Its participants | Costs, individual shares, debts and repayments |
| Space with accounts | Its participants | Joint cash, contributions, purchases, pots and budgets |
| Private space budget | Its owner alone | The owner's share of expenses against a private limit |
| Family report | Members with the necessary read grants | Authorized personal and joint totals, counted once |

A space defines membership. An expense group organizes related movements within personal finances or a household. A couple spending joint funds on a holiday can create a household expense group without inviting anyone again. A trip with other payers needs a space. Mirror spaces without accounts into the existing personal expense group list, with a link back to the space and support for archiving.

Use EUR amounts stored as signed 64-bit cents. Keep the currency code explicit. Store dates separately from sync timestamps. A settlement, category allocation or pot withdrawal must never introduce a second copy of the underlying bank movement.

## Navigation

- Start on Home. Keep Transactions in place. Wallet always offers access to Shared. Creating or joining the first space makes Shared available in the center of the tab bar. One setting restores the center add button. Keep manual entry accessible from Home in either layout.
- Shared opens on Spaces, with People alongside it. Show the joint balance or the user's outstanding amount on each card. Support optional Home pins, reordering and an archived section.
- Creating a space asks for a name, icon, whether it has accounts and the participant's display name. Allow a space to gain a joint account later. Joining uses a link, QR or code and a display name.
- Use one household dashboard with details reachable from its cards. Open trips on Expenses with Balances and Reports alongside. Participant avatars open authorized read-only views. Keep joint badges, sync state and debt indicators compact.
- Follow the existing [design system](decisions/0003-the-ring.md). Provide English and Spanish resources, accessible labels for icon actions and amounts formatted in the device locale.

## Personal foundations

**Category allocation.** Split a movement across multiple categories. Offer the remaining amount for the next row. Require the exact total before saving. A EUR 100 debit allocated as 80 for food and 20 for toiletries must debit the account once, charge each budget its share, and survive editing, export, restore and app upgrades.

**Savings pots.** Cash accounts can have multiple virtual reserves. Exclude investments. Keep the full account balance visible when collapsed. Expand to show each pot and the unreserved amount. Optional targets and monthly reminders prompt manual actions. Cents never moves money at a bank or allocates reserves on a timer.

| Action | Bank balance | Reserved | Unreserved |
| --- | --- | --- | --- |
| Reserve 100 | Unchanged | +100 | −100 |
| Spend 30 from that pot | −30 | −30 | Unchanged |
| Release the remaining 70 | Unchanged | −70 | +70 |

Deleting a pot releases its balance. Ordinary spending may leave unreserved funds negative. Show the shortfall and offer manual adjustment without rejecting a real bank debit. With 800 reserved and 750 remaining in the account, warn about 50. Never silently choose which pot to reduce.

## Expenses and people

Use a compact share sheet from an existing or newly captured movement, its notification, or a space. Preserve the original bank record when sharing, editing or unsharing. Resolve affected settlements before reversing a settled allocation.

- One payer, any nonempty subset of participants, including a subset that excludes the payer. Start with everyone splitting equally. Allocate leftover cents in deterministic participant order. Accept exact amounts totaling the expense. Reject invalid totals and duplicate participants.
- Show a manual participant's expenses even if they have no device. An administrator confirms when a connected participant claims an existing entry. Recognize the same authenticated identity across groups. Never merge by display name alone.
- Allow selecting an existing person, linking aliases and undoing links. These actions change only the local person's combined view. They grant no access, change no public names and settle no debts. Support standalone debts without a space or address book permission.
- Show original history and a simplified payment proposal within each space. Net balances sum to zero. Each transfer must reduce an outstanding balance. Support partial and full manual settlement. Show aggregate balances by person across groups without automatically offsetting debts or mixing in the joint fund.
- Reuse recurring movement rules for joint purchases and recurring splits. Record one payer and the participating subset. Generating the same occurrence from two devices must create one charge. Turning a rule off preserves historical occurrences.

### Example of a trip crossing two months

One member pays EUR 100 for five people in August. The space records 100 once. Each private trip budget consumes 20 immediately, regardless of who paid and whether a shared trip budget exists. A shared trip budget covers the whole trip. A private budget can optionally break down the total by category.

The payer's personal expenses initially show 100. Others see a debt of 20 each and zero personal expense until they pay. After one repayment the payer's expense is 80. After all four repay in September, the payer's August report shows 20. Repayments reduce the original expense and generate no ordinary income. Bank movements retain their real settlement dates. Debtors record their personal spending when they actually pay.

A shared expense can have a different personal category for each user. Offer the last personal category chosen for the selected space category, with independent edits. Keep personal associations private. Merchant-based auto-classification stays off.

## Household accounts

Start joint accounts with a manually entered opening balance. Allow several accounts per space, all using the same space categories and monthly budgets. Names, icons, colors and filing decisions sync across members. Keep personal categories independent. Create one personal contribution category named after the space when it gains an account.

Show joint accounts and movements by default with a space badge and filters. Group unfiled purchases with the personal queue. Filing on one phone clears the shared item on both. Only combine bank captures automatically with unequivocal evidence. Offer review and undo for suspected duplicates. Distinct manual entries remain separate until corrected.

| Event | Household result | Personal result |
| --- | --- | --- |
| Joint card pays 80 for groceries | Debit 80 and charge the grocery budget once | No personal spending or member debt |
| Personal card advances 80 for the household | Charge groceries now, leave joint cash unchanged and record a credit | Debit 80, classify under household contributions |
| Joint card pays 80 for a member's private purchase | Debit 80, record a claim against that member | Show the obligation until repayment |
| Member deposits cash to meet a contribution | Credit joint cash and reduce the pending commitment | Debit personal cash and record the contribution once |

Set optional fixed monthly commitments per member, due date and destination. Use reminders and manual recording. Default to offsetting a personal advance against the next commitment. Also support reimbursement, participant splitting or a voluntary payment without debt. Without a scheduled commitment, show what the fund owes.

For a 500 commitment and an 80 advance, a 420 deposit completes 500 of contributions. Household cash rises by 420. An 800 advance can cover one 500 commitment and leave 300 credit. Support repayment or carry-forward of the remainder. Show missed amounts by month and allow explicit adjustment. An unpaid commitment is owed to the fund, independently of personal debts.

Report personal contributions separately from consumption. Keep personal net worth unchanged by debts or joint ownership. Offer the total including joint balances as a secondary metric and a debt indicator linking to Shared. Household reports support an individual joint account or all of them. Family reports include authorized personal finances, count joint accounts once and remove internal transfers, contributions and advance reimbursements from income and consumption.

## Privacy and synchronization

Sharing requires no email or password. A device gets an anonymous identity when needed. A display name alone gives no authority. Support multiple administrators and ordinary members. Restrict destructive space operations, membership management and role changes to authorized administrators.

- Keep private records on-device except explicit read grants and existing opt-in backups. Keep raw banking notifications, credentials, unrelated groups and private trip limits out of shared data. Never request banking credentials.
- Require end-to-end encryption for synced financial content. Use maintained authenticated encryption libraries and protected local key storage. Keep membership and key distribution separate from personal read grants. Do not send decryption keys in server logs, query strings, diagnostics or public fixtures. The service can still observe metadata such as membership and update times.
- Treat direct invitations as bearer secrets. Allow expiry and revocation and limit repeated guesses. Enforce access on the server for every space. A former member must lose future access, including new keys. Joining a household must never implicitly grant access to personal accounts.
- Personal sharing is per recipient, independent in each direction and read-only. Expose authorized accounts, movements, reports, recurring items, investments and budgets within the household only. Revoke future access and remove the cached copy and derived reports on next contact. A disconnected device can keep its last authorized copy indefinitely. Previously exported copies cannot be recalled.
- Support protected device transfer, recovery from protected backups and administrator-assisted restoration of membership. Offer a recovery key when no other administrator exists. A lost sole device without backup, recovery key or administrator can result in permanent loss. Recovery of membership alone cannot recover lost local records.
- Queue local edits durably. Retry idempotently after reconnect. Last server-accepted write wins for conflicting edits to one record. Propagate deletion markers to prevent stale copies from reappearing. Use a small sync icon with detail on demand. Allow offline reporting, editing and export. Invites and access changes require the server.
- Allow notification preferences per space and event. Avoid repeating a bank alert already shown on the same device. Keep server-side notification payloads free of financial details.
- Distinguish archive, leave and administrator deletion. Warn about outstanding balances, offer export and preserve personal history. Provide a settlement summary before archiving and allow reuse of the participant list. Confirm destructive operations and offer immediate undo where possible. No long-term trash.

## Delivery and acceptance

Track implementation in order. The following gates describe expected results. Check the linked issues for implementation status.

1. [#172](https://github.com/anderescaray/cents/issues/172) Agree on the financial and privacy contracts.
2. [#173](https://github.com/anderescaray/cents/issues/173) Verify local allocations, pots and private budgets against existing data and backups.
3. [#174](https://github.com/anderescaray/cents/issues/174) Exercise encrypted sync, invitations, access isolation and recovery with independent devices.
4. [#175](https://github.com/anderescaray/cents/issues/175) Verify shared expenses, remainder cents, repayments across months, budget privacy and linked people.
5. [#176](https://github.com/anderescaray/cents/issues/176) Exercise joint capture, filing, recurring rules, contribution credits, reversals and shortfalls.
6. [#177](https://github.com/anderescaray/cents/issues/177) Verify read-only access including server-side denial of edits, revocation after offline use and family consolidation.
7. [#178](https://github.com/anderescaray/cents/issues/178) Test a clean install and an upgrade. Run formatting, static checks, unit and migration suites and a debug build. Inspect actual test results. Validate both languages and two physical devices. Inspect sync traffic and stored payloads with synthetic fixtures. Confirm that shared operations can be retried after service interruption without duplicate money.

Use a free-tier deployment for small groups, with no paid provisioning. Document quota and availability limits before onboarding. Keep provider-specific transport separate from local accounting. Do not publish a release until final verification and owner acceptance.

## Deferred

Bank connectivity, historical imports for joint accounts, automated contribution detection, merchant rules, percentage or weighted splits, receipt scanning, multiple payers, currency conversion, web participation, pot-to-trip automation, per-purchaser statistics, automatic debt matching, granular personal sharing and biometric lock are outside the initial scope. Exclude daily spending forecasts, compulsory sign-up and analytics.

## Engineering handoff for the next session

This is a target specification, not a feature-completion claim. The implementation is on
[feat/shared-finances](https://github.com/anderescaray/cents/tree/feat/shared-finances)
in [draft PR #180](https://github.com/anderescaray/cents/pull/180). This document lives on
[docs/shared-finances](https://github.com/anderescaray/cents/tree/docs/shared-finances)
in [PR #179](https://github.com/anderescaray/cents/pull/179). If neither has landed, fetch both
branches. Read this document via `git show origin/docs/shared-finances:docs/shared-finances.md`
and check out the **existing feature branch**. Starting over from main will omit the changes.
Check the latest commits and CI before working. Keep the two PRs separate.

### Code map and remaining work

Use the acceptance examples above as tests. Work through the issues in order. Code presence
alone does not close an issue. The package root is `app/src/main/java/io/github/anderescaray/cents`.

1. **Local finance (#173).** Room v16 adds category allocations with migration, DAO queries,
   form and JSON backup changes. Savings pots and group limits use Preferences DataStore.
   Verify the generated schema, v15 upgrade, filters, refund handling, CSV and JSON round trips.
   Add backup/restore coverage for pots and limits, ensure restored IDs cannot inherit stale
   reserves, verify withdrawing a pot for a real expense and the deficit warning. Include the
   tests under data/local, data/export, domain/model and ui/feature/transactionform.
2. **Transport (#174).** Read sharedsync, shared/SharedStore, SpaceRecords, SharedRefreshWorker,
   SpacesRecovery and supabase/migrations. Shared data currently uses a local serialized book
   in DataStore. Server records are encrypted individually. Check crash consistency, idempotent
   retries, loss of a join response, stale writes and tombstones. Remote acknowledgements
   must not enter the outbox again. The current refresh strategy uses foreground polling and
   constrained periodic work. Assess paging, quotas, and eventual replacement of whole-book
   writes before scaling. Audit Android backup exclusions for private shared caches and keys.
   Test role enforcement, removal, key rotation, revocable invitations, recovery and replay
   handling. Owner/member support is not the final multi-administrator model. Verify the
   distinction between an installation identifier and an authenticated member. Test QR and
   manual codes on two devices. Design verified links without leaking bearer secrets.
3. **Expenses (#175).** The shared package provides local spaces, direct contacts, aliases,
   split forms, totals and settlement suggestions. Test rounding, partial settlement and
   linking/unlinking. Do not equate name matching with permission to claim an existing member.
   Finish participant claiming, sharing from new movements and notifications, undo/unshare,
   recurring expenses, trip closure and export. Wire group creation and archiving to the
   existing personal groups. A manual settlement in the space does not by itself reconcile
   the personal bank ledger. Implement the cross-month example above, including category
   mapping, reimbursements and the debtor side. Persist a stable link to the original row.
4. **Households (#176).** Review household, ShareExpenseButton and ui/SharingNavigation.
   Verify balances, joint transfers, contribution carry-over, advances, budgets and pots.
   Finish integration with personal contribution reporting and the automatic household
   category. Complete the unified movement history, shared filing inbox, recurring entries,
   shared category management, optional Home pins, configurable alerts and safe deduplication
   of bank captures. A joint expense must not change a personal account balance.
5. **Private read access (#177).** The family package and private_views SQL are preliminary.
   The grant UI is deliberately disconnected. Keep it disabled until authorization tests pass.
   Validate reader identity, explicit consent, separate keys, device transfer, outgoing grant
   removal, cached offline reads and purge on reconnect. Check that recipients cannot edit
   the source ledger or access other spaces. Implement FamilyPanel, read-only screens and
   consolidated household reports without double counting. Keep private trip limits private.
6. **Verification (#178).** Run the full gates with JDK 25, Android SDK 37 and the checked-in
   Gradle wrapper. Inspect XML test counts and failures, verify Spanish and English, navigation
   with the center button on/off, and a clean install plus upgrade. Test two installations
   with synthetic money and a disposable backend before using real data. Validate the
   dependency added for QR scanning (JourneyApps ZXing embedded), permission denial and
   landscape behavior. Check git status after formatting and include intentional changes only.

### Backend setup for development

The app should build with both sync properties absent. Do not create a paid project. Test
migrations locally first. Apply all SQL in supabase/migrations in version order on a clean
local Supabase instance. Run the scripts in supabase/tests in a disposable test database.
Add negative tests for the private view RPCs, including unauthorized readers and revoked grants.
Local PostgreSQL emulation does not validate Supabase Auth, PostgREST, or Android Keystore.

When device testing is ready, guide the owner through creating a free Supabase project,
enabling anonymous sign-in and configuring abuse protection. Use only a project reference and
a publishable client key in the untracked root local.properties, alongside sdk.dir if needed.

```properties
cents.supabase.project=<project-reference>
cents.supabase.publishable=<publishable-client-key>
```

Rebuild both installations. Never put a service-role key, recovery code, live invitation,
personal example or real financial record into the repository, PR logs or screenshots.
Do not ask for secrets in chat. Check RLS and RPC permissions before allowing live use.

### Delivery rules

Continue autonomously with English conventional commits, the owner's GitHub noreply co-author
trailer from the feature commits, localized strings, issue references and focused PR updates.
Preserve existing data. Respect the repo guidance on migrations, testing, scope and reviews.
No release, tag, billing activation or production deployment as part of this handoff. Keep the
PR in draft while verification is incomplete. Report the exact outstanding checks and guide
the owner through setup and device testing only after the remaining independent work.
