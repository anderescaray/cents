package io.github.anderescaray.cents.shared

/** A whole in basis points, so that a percentage with two decimals is an exact integer. */
internal const val WHOLE_POINTS = 10_000

/** The weights a person can be given: two for a couple in one room, never nothing. */
internal val WEIGHTS = 1..999

private const val POINTS_PER_PERCENT = 100
private const val DECIMALS = 2
private val PERCENT = Regex("([0-9]{0,3})(?:[.,]([0-9]{0,2}))?")

/** What each person takes of [cents] when [points], in basis points, say how. They must come to 100 %. */
fun percentShares(
    cents: Long,
    points: Map<String, Int>,
): Map<String, Long> {
    require(points.values.all { it >= 0 } && points.values.sumOf { it.toLong() } == WHOLE_POINTS.toLong())
    return largestRemainder(cents, points)
}

/** What each person takes of [cents] when they count for [weights]: 2, 1 and 1 is a half and two quarters. */
fun weightedShares(
    cents: Long,
    weights: Map<String, Int>,
): Map<String, Long> {
    require(weights.isNotEmpty() && weights.values.all { it in WEIGHTS })
    return largestRemainder(cents, weights)
}

/**
 * Everybody's part rounded down, and the cents left over one each to whoever lost most by it. Two who
 * lost the same go by id, which every phone sorts alike.
 */
private fun largestRemainder(
    cents: Long,
    parts: Map<String, Int>,
): Map<String, Long> {
    require(cents >= 0)
    val total = parts.values.sumOf { it.toLong() }
    // Taken apart first, because cents times a part does not fit a Long for a large enough amount.
    val each = cents / total
    val rest = cents % total
    val ids = parts.keys.sorted()
    val floor = ids.associateWith { each * parts.getValue(it) + rest * parts.getValue(it) / total }
    val left = (cents - floor.values.sum()).toInt()
    val lucky = ids.sortedByDescending { rest * parts.getValue(it) % total }.take(left).toSet()
    return floor.mapValues { (id, share) -> if (id in lucky) share + 1L else share }
}

/** An even split to start from. It comes to exactly 100 %, so in three parts one is 33.34. */
fun evenPoints(people: Set<String>): Map<String, Int> =
    equalShares(WHOLE_POINTS.toLong(), people).mapValues { it.value.toInt() }

/** Who carries the odd cents of [equalShares]. Nobody, when it divides evenly. */
fun extraCent(
    cents: Long,
    people: Set<String>,
): Set<String> {
    require(cents >= 0 && people.isNotEmpty())
    return people.sorted().take((cents % people.size).toInt()).toSet()
}

/**
 * What was typed, in basis points, or null when it is no percentage. As in an amount, either
 * separator will do, and `33,` or `,5` is a number somebody is halfway through.
 */
fun parsePercent(typed: String): Int? {
    val (whole, decimals) = PERCENT.matchEntire(typed.trim())?.destructured ?: return null
    return if (whole.isEmpty() && decimals.isEmpty()) {
        null
    } else {
        val points = (whole.toIntOrNull() ?: 0) * POINTS_PER_PERCENT + decimals.padEnd(DECIMALS, '0').toInt()
        points.takeIf { it <= WHOLE_POINTS }
    }
}

/** [points] as they are typed, with nothing after the number that says nothing: 50, 33.5, 33.33. */
fun formatPercent(
    points: Int,
    separator: Char,
): String {
    require(points >= 0)
    val whole = (points / POINTS_PER_PERCENT).toString()
    val decimals = (points % POINTS_PER_PERCENT).toString().padStart(DECIMALS, '0').trimEnd('0')
    return if (decimals.isEmpty()) whole else "$whole$separator$decimals"
}
