package io.github.anderescaray.cents.data.local.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v16 to v17: pots and group limits move into the database, and with them come shared spaces, what
 * ties a movement to one, and the view the reports add up.
 *
 * Additive throughout. With no links and no refunds the view gives back the same rows the reports
 * used to filter for themselves, so no figure moves.
 */
val MIGRATION_16_17 =
    object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) = STATEMENTS.forEach(db::execSQL)
    }

private const val CASCADE = "ON UPDATE NO ACTION ON DELETE CASCADE"

private val STATEMENTS =
    listOf(
        """
        CREATE TABLE IF NOT EXISTS `pots` (`id` TEXT NOT NULL, `accountId` INTEGER NOT NULL,
            `name` TEXT NOT NULL, `targetMinor` INTEGER, `monthlyMinor` INTEGER, `currency` TEXT NOT NULL,
            `changes` TEXT NOT NULL, PRIMARY KEY(`id`),
            FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) $CASCADE)
        """,
        "CREATE INDEX IF NOT EXISTS `index_pots_accountId` ON `pots` (`accountId`)",
        """
        CREATE TABLE IF NOT EXISTS `group_limits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `groupId` INTEGER NOT NULL, `categoryId` INTEGER, `amountMinor` INTEGER NOT NULL,
            `currency` TEXT NOT NULL,
            FOREIGN KEY(`groupId`) REFERENCES `movement_groups`(`id`) $CASCADE,
            FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) $CASCADE)
        """,
        """
        CREATE UNIQUE INDEX IF NOT EXISTS `index_group_limits_groupId_categoryId_currency`
            ON `group_limits` (`groupId`, `categoryId`, `currency`)
        """,
        "CREATE INDEX IF NOT EXISTS `index_group_limits_categoryId` ON `group_limits` (`categoryId`)",
        """
        ALTER TABLE `transactions` ADD COLUMN `potId` TEXT
            REFERENCES `pots`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
        """,
        "CREATE INDEX IF NOT EXISTS `index_transactions_potId` ON `transactions` (`potId`)",
        "ALTER TABLE `movement_groups` ADD COLUMN `spaceId` TEXT",
        """
        CREATE TABLE IF NOT EXISTS `shared_spaces` (`id` TEXT NOT NULL, `state` TEXT NOT NULL,
            `version` INTEGER NOT NULL, PRIMARY KEY(`id`))
        """,
        """
        CREATE TABLE IF NOT EXISTS `shared_records` (`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL,
            `value` TEXT NOT NULL, PRIMARY KEY(`spaceId`, `id`),
            FOREIGN KEY(`spaceId`) REFERENCES `shared_spaces`(`id`) $CASCADE)
        """,
        """
        CREATE TABLE IF NOT EXISTS `shared_settings` (`id` INTEGER NOT NULL, `selfId` TEXT NOT NULL,
            `value` TEXT NOT NULL, PRIMARY KEY(`id`))
        """,
        """
        CREATE TABLE IF NOT EXISTS `shared_links` (`transactionId` INTEGER NOT NULL, `spaceId` TEXT NOT NULL,
            `recordId` TEXT NOT NULL, `role` TEXT NOT NULL, `categoryId` INTEGER, PRIMARY KEY(`transactionId`),
            FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) $CASCADE)
        """,
        """
        CREATE INDEX IF NOT EXISTS `index_shared_links_spaceId_recordId`
            ON `shared_links` (`spaceId`, `recordId`)
        """,
        """
        CREATE TABLE IF NOT EXISTS `expense_refunds` (`expenseId` INTEGER NOT NULL, `refundId` INTEGER NOT NULL,
            `amountMinor` INTEGER NOT NULL, PRIMARY KEY(`expenseId`, `refundId`),
            FOREIGN KEY(`expenseId`) REFERENCES `transactions`(`id`) $CASCADE,
            FOREIGN KEY(`refundId`) REFERENCES `transactions`(`id`) $CASCADE)
        """,
        "CREATE INDEX IF NOT EXISTS `index_expense_refunds_refundId` ON `expense_refunds` (`refundId`)",
        REPORT_ROWS_V17,
    )

/** Exactly as Room writes it, which is how it recognises the view as its own. */
private const val REPORT_ROWS_V17 = """CREATE VIEW `report_rows` AS SELECT id, accountId, groupId, kind, date, categoryId,
       part - (refunded * (prior + part) / total - refunded * prior / total) AS amountMinor
FROM (
    SELECT t.id AS id, t.accountId AS accountId, t.groupId AS groupId, t.kind AS kind, t.date AS date,
           COALESCE(p.categoryId, t.categoryId) AS categoryId,
           COALESCE(p.amountMinor, t.amountMinor) AS part,
           t.amountMinor AS total,
           COALESCE((SELECT SUM(e.amountMinor) FROM category_allocations e
                     WHERE e.transactionId = t.id AND e.position < p.position), 0) AS prior,
           COALESCE((SELECT SUM(r.amountMinor) FROM expense_refunds r WHERE r.expenseId = t.id), 0) AS refunded
    FROM transactions t
    LEFT JOIN category_allocations p ON p.transactionId = t.id
    WHERE t.transferId IS NULL AND t.tradeId IS NULL
      AND NOT EXISTS (SELECT 1 FROM shared_links l WHERE l.transactionId = t.id AND l.role = 'RECEIVED')
)
WHERE refunded < total"""
