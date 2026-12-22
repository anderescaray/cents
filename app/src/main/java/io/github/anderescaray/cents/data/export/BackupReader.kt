package io.github.anderescaray.cents.data.export

import io.github.anderescaray.cents.domain.model.Backup
import io.github.anderescaray.cents.domain.model.BackupAccount
import io.github.anderescaray.cents.domain.model.BackupAdjustment
import io.github.anderescaray.cents.domain.model.BackupBudget
import io.github.anderescaray.cents.domain.model.BackupCaptureMatch
import io.github.anderescaray.cents.domain.model.BackupCategory
import io.github.anderescaray.cents.domain.model.BackupGroup
import io.github.anderescaray.cents.domain.model.BackupGroupLimit
import io.github.anderescaray.cents.domain.model.BackupLink
import io.github.anderescaray.cents.domain.model.BackupPostponement
import io.github.anderescaray.cents.domain.model.BackupPot
import io.github.anderescaray.cents.domain.model.BackupRefund
import io.github.anderescaray.cents.domain.model.BackupReminder
import io.github.anderescaray.cents.domain.model.BackupRule
import io.github.anderescaray.cents.domain.model.BackupShared
import io.github.anderescaray.cents.domain.model.BackupSpace
import io.github.anderescaray.cents.domain.model.BackupTransaction
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant

/**
 * What came back when a file was opened.
 *
 * A file the owner chose can be anything at all — the wrong file, a file from a newer version of
 * this app, a file that was half written when the phone died. Each of those is a different
 * sentence to say, and saying the right one is most of what makes a restore trustworthy: the
 * failure mode to design against is not a crash, it is a restore that half works.
 */
sealed interface BackupParse {
    /** A file this app can read, with everything that is in it. */
    data class Restorable(
        val backup: Backup,
    ) : BackupParse

    /** Not a Cents backup at all — the wrong file, most likely. */
    data object NotABackup : BackupParse

    /**
     * Written by a later version of the app than this one.
     *
     * Refused rather than read as far as it goes. A newer file may hold tables and columns this
     * version has never heard of, and restoring the parts it recognises would produce something
     * that looks complete and has quietly lost the rest.
     */
    data class TooNew(
        val fileVersion: Int,
        val appVersion: Int,
    ) : BackupParse

    /** The right shape, but something inside it is not readable. */
    data class Damaged(
        val detail: String,
    ) : BackupParse
}

/**
 * Reads a backup file back into something the app can restore from.
 *
 * The mirror of [BackupWriter], and written by hand for the same reason: the file format is a
 * deliberate decision rather than whatever the class names happen to be, and the round trip is
 * pinned by a test that writes a backup and reads it back rather than by two annotations trusting
 * each other.
 *
 * **Older files are read; newer ones are refused.** A v2 backup has no `transferId` because
 * transfers did not exist when it was written, and a field that is absent reads as null — which
 * is exactly what it means. A v5 file might have a table this version cannot see, so it is turned
 * away rather than partly understood.
 *
 * @suppress TooManyFunctions — one small function per table, mirroring [BackupWriter] for the
 * same reason: each says what one row of the file becomes and nothing else, and merging them is
 * what the length rule objects to first.
 */
@Suppress("TooManyFunctions")
object BackupReader {
    /**
     * @param appSchemaVersion the version this app writes, which is the highest it can read.
     */
    fun parse(
        text: String,
        appSchemaVersion: Int,
    ): BackupParse {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        val version =
            root
                ?.get("schemaVersion")
                ?.jsonPrimitive
                ?.longOrNull
                ?.toInt()
        return when {
            // Both marks of a Cents backup have to be there. A stray JSON file that happens to
            // carry a `schemaVersion` is still not this.
            root == null || version == null || root["accounts"] !is JsonArray -> {
                BackupParse.NotABackup
            }

            version > appSchemaVersion -> {
                BackupParse.TooNew(version, appSchemaVersion)
            }

            else -> {
                runCatching { BackupParse.Restorable(read(root, version)) }
                    .getOrElse { failure -> BackupParse.Damaged(failure.message ?: "unreadable") }
            }
        }
    }

    private fun read(
        root: JsonObject,
        version: Int,
    ): Backup {
        val portfolio = root.portfolio(version)
        return Backup(
            schemaVersion = version,
            exportedAt =
                root.string("exportedAt")?.let { runCatching { Instant.parse(it) }.getOrNull() }
                    ?: Instant.EPOCH,
            accounts = root.rows("accounts", ::account),
            categories = root.rows("categories", ::category),
            transactions = root.rows("transactions", ::transaction),
            holdings = portfolio.holdings,
            trades = portfolio.trades,
            values = portfolio.values,
            // Absent before a backup carried subscriptions, and read as none.
            rules = root.rows("recurringRules", ::rule),
            reminders = root.rows("ruleReminders", ::reminder),
            budgets = root.rows("budgets") { budget(it, version) },
            groups = root.rows("groups", ::group),
            postponements = root.rows("rulePostponements", ::postponement),
            // Absent before a balance could be corrected, and read as none.
            adjustments = root.rows("balanceAdjustments", ::adjustment),
            // Absent before capture recognised a subscription's charge, and read as none.
            captureMatches = root.rows("captureMatches", ::captureMatch),
            pots = root.rows("pots", ::pot),
            groupLimits = root.rows("groupLimits", ::groupLimit),
            shared = (root["shared"] as? JsonObject)?.let(::shared),
        )
    }

    private fun account(row: JsonObject) =
        BackupAccount(
            id = row.requireLong("id"),
            name = row.requireString("name"),
            type = row.requireString("type"),
            currency = row.requireString("currency"),
            openingBalanceMinor = row.requireLong("openingBalanceMinor"),
            colorArgb = row.requireLong("colorArgb").toInt(),
            archived = row.boolean("archived"),
            sortOrder = row.requireLong("sortOrder").toInt(),
        )

    private fun category(row: JsonObject) =
        BackupCategory(
            id = row.requireLong("id"),
            name = row.requireString("name"),
            kind = row.requireString("kind"),
            colorArgb = row.requireLong("colorArgb").toInt(),
            parentId = row.long("parentId"),
            archived = row.boolean("archived"),
            sortOrder = row.requireLong("sortOrder").toInt(),
            emoji = row.string("emoji"),
        )

    private fun transaction(row: JsonObject) =
        BackupTransaction(
            id = row.requireLong("id"),
            accountId = row.requireLong("accountId"),
            categoryId = row.long("categoryId"),
            kind = row.requireString("kind"),
            amountMinor = row.requireLong("amountMinor"),
            currency = row.requireString("currency"),
            date = row.requireLong("date"),
            note = row.string("note"),
            // Absent in a file written before transfers or trades existed, which is what a
            // null means here anyway: this movement is half of nothing.
            transferId = row.long("transferId"),
            tradeId = row.long("tradeId"),
            ruleId = row.long("ruleId"),
            groupId = row.long("groupId"),
            potId = row.string("potId"),
            tradeResult = row.boolean("tradeResult"),
            allocations =
                row.rows("allocations") {
                    CategoryAllocation(it.requireLong("categoryId"), it.requireLong("amountMinor"))
                },
        )

    private fun rule(row: JsonObject) =
        BackupRule(
            id = row.requireLong("id"),
            name = row.requireString("name"),
            accountId = row.requireLong("accountId"),
            categoryId = row.long("categoryId"),
            kind = row.requireString("kind"),
            amountMinor = row.requireLong("amountMinor"),
            currency = row.requireString("currency"),
            frequency = row.requireString("frequency"),
            intervalDays = row.long("intervalDays")?.toInt(),
            startDate = row.requireLong("startDate"),
            endDate = row.long("endDate"),
            mode = row.requireString("mode"),
            active = row.boolean("active"),
            lastGenerated = row.long("lastGenerated"),
        )

    private fun reminder(row: JsonObject) =
        BackupReminder(
            ruleId = row.requireLong("ruleId"),
            offsetDays = row.requireLong("offsetDays").toInt(),
        )

    private fun postponement(row: JsonObject) =
        BackupPostponement(
            ruleId = row.requireLong("ruleId"),
            occurrence = row.requireLong("occurrence"),
            postponedTo = row.requireLong("postponedTo"),
        )

    private fun adjustment(row: JsonObject) =
        BackupAdjustment(
            accountId = row.requireLong("accountId"),
            amountMinor = row.requireLong("amountMinor"),
            currency = row.requireString("currency"),
            date = row.requireLong("date"),
        )

    private fun captureMatch(row: JsonObject) =
        BackupCaptureMatch(
            id = row.requireLong("id"),
            chargeTransactionId = row.long("chargeTransactionId"),
            wroteCharge = row.boolean("wroteCharge"),
            ruleId = row.long("ruleId"),
            occurrence = row.long("occurrence"),
            previousLastGenerated = row.long("previousLastGenerated"),
            postponedTo = row.long("postponedTo"),
            accountId = row.requireLong("accountId"),
            kind = row.requireString("kind"),
            amountMinor = row.requireLong("amountMinor"),
            currency = row.requireString("currency"),
            date = row.requireLong("date"),
            note = row.requireString("note"),
        )

    private fun budget(
        row: JsonObject,
        version: Int,
    ) = BackupBudget(
        // Null is the general budget, which only a file from v14 on can hold: before it, a budget
        // without a category is a damaged file, not a limit the owner never set.
        categoryId =
            if (version >= GENERAL_BUDGET_SCHEMA) row.optionalLong("categoryId") else row.requireLong("categoryId"),
        amountMinor = row.requireLong("amountMinor"),
        currency = row.requireString("currency"),
    )

    private fun group(row: JsonObject) =
        BackupGroup(
            id = row.requireLong("id"),
            name = row.requireString("name"),
            startDate = row.long("startDate"),
            endDate = row.long("endDate"),
            archived = row.boolean("archived"),
            spaceId = row.string("spaceId"),
        )

    private fun pot(row: JsonObject) =
        BackupPot(
            id = row.requireString("id"),
            accountId = row.requireLong("accountId"),
            name = row.requireString("name"),
            targetMinor = row.optionalLong("targetMinor"),
            monthlyMinor = row.optionalLong("monthlyMinor"),
            currency = row.requireString("currency"),
            // Read here so that a damaged list refuses the file rather than breaking a screen later.
            changes = row.element("changes").toString().also { Json.decodeFromString<List<List<Long>>>(it) },
        )

    private fun groupLimit(row: JsonObject) =
        BackupGroupLimit(
            groupId = row.requireLong("groupId"),
            categoryId = row.optionalLong("categoryId"),
            amountMinor = row.requireLong("amountMinor"),
            currency = row.requireString("currency"),
        )

    private fun shared(root: JsonObject) =
        BackupShared(
            selfId = root.requireString("selfId"),
            settings = root.element("settings").toString(),
            spaces =
                root.rows("spaces") { row ->
                    BackupSpace(
                        id = row.requireString("id"),
                        state = row.element("state").toString(),
                        records = (row.element("records") as JsonObject).mapValues { it.value.toString() },
                    )
                },
            links =
                root.rows("links") {
                    BackupLink(
                        transactionId = it.requireLong("transactionId"),
                        spaceId = it.requireString("spaceId"),
                        recordId = it.requireString("recordId"),
                        role = it.requireString("role"),
                        categoryId = it.optionalLong("categoryId"),
                    )
                },
            refunds =
                root.rows("refunds") {
                    BackupRefund(it.requireLong("expenseId"), it.requireLong("refundId"), it.requireLong("amountMinor"))
                },
        )
}

/** The first schema whose budgets can have no category: the general budget. */
private const val GENERAL_BUDGET_SCHEMA = 14
