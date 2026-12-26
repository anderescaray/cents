package io.github.anderescaray.cents.shared

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A list being put in order by hand. The order lives here while it is moved about, so a row lands
 * where it was let go without waiting for anything to be written.
 *
 * A row is always laid out in its place, and drawn away from it by its [slip]. Whatever changes the
 * order changes both at once, so nothing jumps, and what is left of the slip is animated away.
 *
 * Over detekt's function limit: a finger, a screen reader and the layout each ask it their own thing.
 */
@Suppress("TooManyFunctions")
@Stable
internal class SharedReorder(
    ids: List<String>,
    private val scope: CoroutineScope,
    /** True where the phone was told to animate nothing: rows still follow the finger. */
    private val still: Boolean = false,
    /** Each time the held row takes another place. */
    private val onStep: () -> Unit = {},
) {
    var order by mutableStateOf(ids)
        private set
    var held by mutableStateOf<String?>(null)
        private set

    /** The last one held, which stays over the others until it has landed. */
    var front by mutableStateOf<String?>(null)
        private set

    /** Where the list begins in what scrolls. */
    var start = 0f
        internal set

    /** How far the finger has taken the held row from where it was picked up. */
    var pulled = 0f
        private set
    private var pickedAt = 0f
    private var pickedFrom = ids
    private val heights = mutableMapOf<String, Int>()
    private val slips = mutableMapOf<String, Slip>()

    private class Slip {
        var by by mutableFloatStateOf(0f)
        var speed = 0f
        var landing: Job? = null
    }

    fun slip(id: String): Float = slipOf(id).by

    private fun slipOf(id: String) = slips.getOrPut(id, ::Slip)

    fun height(id: String): Int = heights[id] ?: 0

    fun measured(
        id: String,
        height: Int,
    ) {
        heights[id] = height
    }

    /** Where [id] is laid out. */
    fun top(id: String): Int = order.takeWhile { it != id }.sumOf(::height)

    /** Where [id] is drawn. */
    fun drawnAt(id: String): Float = top(id) + slip(id)

    /** False when another finger already holds a row. */
    fun pickUp(id: String): Boolean {
        if (held != null || id !in order) return false
        slipOf(id).landing?.cancel()
        slipOf(id).speed = 0f
        pickedAt = drawnAt(id)
        pickedFrom = order
        pulled = 0f
        held = id
        front = id
        return true
    }

    fun pull(by: Float) {
        val id = held ?: return
        pulled += by
        val size = height(id)
        val room = order.sumOf(::height) - size
        val drawn = (pickedAt + pulled).coerceIn(0f, room.toFloat())
        val target = placeFor(id, drawn, drawn + size)
        if (target != order.indexOf(id)) {
            place(id, target)
            onStep()
        }
        slipOf(id).by = drawn - top(id)
    }

    /** It takes a neighbour's place once its edge is past the middle of it, whatever their heights. */
    private fun placeFor(
        id: String,
        top: Float,
        bottom: Float,
    ): Int {
        val from = order.indexOf(id)

        fun middle(index: Int) = top(order[index]) + height(order[index]) / 2f
        val down = (from + 1..order.lastIndex).lastOrNull { bottom > middle(it) }
        return down ?: (0 until from).firstOrNull { top < middle(it) } ?: from
    }

    /** True when it was let go in another place than the one it was picked up from. */
    fun letGo(): Boolean {
        val id = held ?: return false
        held = null
        land(slipOf(id))
        return order != pickedFrom
    }

    /** One place up or down, for whoever does not drag. */
    fun step(
        id: String,
        by: Int,
    ) {
        val from = order.indexOf(id)
        if (held != null || from < 0 || from + by !in order.indices) return
        front = id
        place(id, from + by)
    }

    /** Somebody came or went meanwhile. The rest stay as they were put. */
    fun keepTo(ids: List<String>) {
        if (ids.toSet() == order.toSet()) return
        if (held !in ids) held = null
        order = order.filter { it in ids } + (ids - order.toSet())
    }

    private fun place(
        id: String,
        index: Int,
    ) {
        val before = order.associateWith(::top)
        order = (order - id).toMutableList().apply { add(index, id) }
        order.forEach {
            val moved = before.getValue(it) - top(it)
            if (it != held && moved != 0) {
                slipOf(it).by += moved
                land(slipOf(it))
            }
        }
    }

    /** Goes on at the speed it had, so that changing its mind halfway does not make it stumble. */
    private fun land(slip: Slip) {
        slip.landing?.cancel()
        if (still) {
            slip.by = 0f
            return
        }
        slip.landing =
            scope.launch {
                animate(slip.by, 0f, slip.speed, spring(Spring.DampingRatioNoBouncy, LANDING)) { by, speed ->
                    slip.by = by
                    slip.speed = speed
                }
                slip.speed = 0f
            }
    }

    private companion object {
        const val LANDING = 700f
    }
}

/** The rows of [state], each at its place. A drag only moves layers: nothing is composed again for it. */
@Composable
internal fun ReorderColumn(
    state: SharedReorder,
    modifier: Modifier = Modifier,
    row: @Composable (id: String) -> Unit,
) {
    val sorted = state.order.sorted()
    Layout(
        // Always composed in the same order, so that a row keeps its finger when it changes place.
        content = { sorted.forEach { id -> key(id) { Box(Modifier.layoutId(id)) { row(id) } } } },
        modifier = modifier.onPlaced { state.start = it.positionInParent().y },
    ) { measurables, constraints ->
        val rows = measurables.map { it.layoutId as String to it.measure(constraints.copy(minHeight = 0)) }
        rows.forEach { (id, row) -> state.measured(id, row.height) }
        layout(constraints.maxWidth, rows.sumOf { it.second.height }) {
            rows.forEach { (id, row) ->
                row.placeWithLayer(0, state.top(id), zIndex = if (state.front == id) 1f else 0f) {
                    translationY = state.slip(id).roundToInt().toFloat()
                }
            }
        }
    }
}

/** What [id] is moved by. It is held from the first touch: there is nothing else to do with it. */
internal fun Modifier.reorderGrip(
    state: SharedReorder,
    id: String,
    onPickUp: () -> Unit,
    onMoved: () -> Unit,
): Modifier =
    pointerInput(state, id) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (!state.pickUp(id)) return@awaitEachGesture
            down.consume()
            onPickUp()
            try {
                drag(down.id) {
                    state.pull(it.positionChange().y)
                    it.consume()
                }
            } finally {
                if (state.letGo()) onMoved()
            }
        }
    }
