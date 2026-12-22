package io.github.anderescaray.cents.household

import io.github.anderescaray.cents.R

internal val HouseKind.label: Int get() =
    when (this) {
        HouseKind.OPEN -> R.string.hh_open
        HouseKind.EXPENSE -> R.string.hh_expense
        HouseKind.INCOME -> R.string.hh_income
        HouseKind.TRANSFER -> R.string.hh_transfer
        HouseKind.DEPOSIT -> R.string.hh_deposit
        HouseKind.ADVANCE -> R.string.hh_advance
        HouseKind.REFUND -> R.string.hh_refund
        HouseKind.PERSONAL -> R.string.hh_personal
        HouseKind.REPAY -> R.string.hh_repay
        HouseKind.PLAN -> R.string.hh_plan
        HouseKind.WAIVE -> R.string.hh_waive
        HouseKind.BUDGET -> R.string.hh_budget
        HouseKind.RESERVE -> R.string.hh_reserve
        HouseKind.RELEASE -> R.string.hh_release
        HouseKind.POT -> R.string.hh_pot
        HouseKind.CLOSE_POT -> R.string.hh_close_pot
        HouseKind.VOID -> R.string.hh_void
    }
