// Named after the feature: the one class here is only what the function answers with.
@file:Suppress("MatchingDeclarationName")

package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.usecase.CaptureParser

/** A movement that looks like the paying of [due]. Only ever offered: the owner says whether it is. */
data class ReturnSuggestion(
    val due: Due,
    val contact: ContactEntry,
    /** Blank when the debt is between two people, outside any space. */
    val spaceName: String,
)

/**
 * The debts [movement] would pay exactly, with somebody its note clearly names. Worked out on this
 * phone and kept nowhere. Every match is handed back, because choosing between them is a guess.
 */
fun SharedBook.suggestReturns(
    movement: Transaction,
    linked: Set<Long>,
): List<ReturnSuggestion> {
    val note = movement.note?.let(::wordsOf).orEmpty()
    val dues = if (note.isEmpty() || !mayBeReturn(movement, linked)) emptyList() else duesMatching(movement)
    // Most movements match no amount, and stop here before anybody's name is read.
    if (dues.isEmpty()) return emptyList()
    val named = contactsNamedIn(note).associateBy { it.id }
    return dues.mapNotNull { due ->
        named[contact(due.other)]?.let { ReturnSuggestion(due, it, spaces.getValue(due.spaceId).name) }
    }
}

private fun SharedBook.mayBeReturn(
    movement: Transaction,
    linked: Set<Long>,
): Boolean =
    movement.amount.currency == "EUR" && !movement.movesNoIncomeOrExpense && movement.link == null &&
        movement.id !in linked && movement.id !in settings.dismissed

private fun SharedBook.duesMatching(movement: Transaction): List<Due> {
    val incoming = movement.kind == TransactionKind.INCOME
    return totals.dues.filter {
        it.incoming == incoming && it.cents == movement.amount.minorUnits && !spaces.getValue(it.spaceId).local.lost
    }
}

/** Whoever [note] names in full, or by a first name nobody else in the book has. */
private fun SharedBook.contactsNamedIn(note: List<String>): List<ContactEntry> {
    val people = people()
    val names =
        contacts().associateWith { contact ->
            contact.memberIds.map { wordsOf(people.getValue(it)) }.filter { it.isNotEmpty() }
        }
    val firstNames =
        names.values
            .flatMap { own -> own.map { it.first() }.distinct() }
            .groupingBy { it }
            .eachCount()
    return names
        .filterValues { own ->
            own.any { name ->
                val first = name.first()
                (name.size > 1 && note.has(name)) || (firstNames[first] == 1 && note.has(listOf(first)))
            }
        }.keys
        .toList()
}

/** Whether [name] stands in these words, whole and in order. *Al* is a word of its own, and never enough. */
private fun List<String>.has(name: List<String>): Boolean =
    name.sumOf { word -> word.count(Char::isLetter) } >= MIN_LETTERS &&
        windowed(name.size).any { it == name }

private fun wordsOf(text: String): List<String> =
    CaptureParser.fold(text).split(BETWEEN_WORDS).filter {
        it.isNotEmpty()
    }

private const val MIN_LETTERS = 3
private val BETWEEN_WORDS = Regex("[^\\p{L}\\p{N}]+")
