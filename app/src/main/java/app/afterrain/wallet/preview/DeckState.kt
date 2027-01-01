package app.afterrain.wallet.preview

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** Screen geometry in px. */
data class DeckMetrics(
    val height: Float, val left: Float, val cardW: Float, val cardH: Float, val strip: Float,
    val stackTop: Float, val detailTop: Float, val bottom: Float, val density: Float,
)

// Critically damped, omega about 17 rad/s: matches the iOS 26 Wallet open (~0.35 s, no bounce).
private const val MOVE = 300f
// Leaving cards are all but gone by the time the detail has mostly arrived.
private const val HIDE = 450f
private const val SHOW = 260f

fun rubber(over: Float, size: Float) = over * size * .55f / (size + .55f * over)
private fun unrubber(shown: Float, size: Float): Float {
    val s = shown.coerceAtMost(size * .95f)
    return s * size / (.55f * (size - s))
}

/**
 * Every card owns a position and a presence spring. A state change only retargets them, so
 * any motion can be interrupted or reversed from where it is, keeping its velocity.
 * Positions are content coordinates: screen y = y - scroll.
 */
class DeckState(
    private val cards: Int, private val scope: CoroutineScope, initial: DeckMetrics, entrance: Boolean = false,
) {
    var metrics by mutableStateOf(initial)
        private set
    val order = mutableStateListOf<Int>().apply { addAll(0 until cards) }
    // True until the launch entrance starts: the visible cards wait below the screen.
    private var waiting = entrance
    val y = List(cards) { Animatable(if (waiting) entryY(it) else slotY(it)) }.toMutableStateList()
    val presence = List(cards) { Animatable(1f) }.toMutableStateList()
    var selected by mutableStateOf<Int?>(null)
        private set
    var shown by mutableIntStateOf(0)
        private set
    var dragging by mutableStateOf<Int?>(null)
        private set
    var scroll by mutableFloatStateOf(0f)
        private set
    /** The card the detail panel is built for. A resting press may move it ahead of [shown]. */
    var detailCard by mutableIntStateOf(0)
        private set
    val openness = Animatable(0f)
    val detail = Animatable(0f)

    private var detailJob: Job? = null
    private var flingJob: Job? = null
    private var flingSpeed = 0f
    private var rawScroll = 0f

    private fun now(block: suspend CoroutineScope.() -> Unit) =
        scope.launch(start = CoroutineStart.UNDISPATCHED, block = block)

    private val maxScroll: Float
        get() = with(metrics) { (stackTop + (cards - 1) * strip + cardH + bottom - height).coerceAtLeast(0f) }

    private fun slotY(slot: Int) = metrics.stackTop + slot * metrics.strip

    // Bunched just under the bottom edge, so the spacing opens up as the stack rises.
    private fun entryY(slot: Int): Float {
        val rest = slotY(slot)
        if (rest >= metrics.height) return rest
        return metrics.height + 8f * metrics.density + (rest - metrics.stackTop) * .14f
    }

    /** Cards still to rise into view; empty once the entrance has started. */
    fun entering(): List<Int> =
        if (waiting) order.filterIndexed { slot, _ -> slotY(slot) < metrics.height } else emptyList()

    /**
     * The entrance is the ordinary move to each slot, on the same spring, so a touch that opens,
     * scrolls or lifts simply takes over from wherever the cards are.
     */
    fun enter() {
        if (!waiting) return
        waiting = false
        moveAll()
    }

    private fun targetY(card: Int): Float {
        val slot = order.indexOf(card)
        val open = selected ?: return slotY(slot)
        if (card == open) return metrics.detailTop + scroll
        // Keep both bands in their original drawing order. The cards behind
        // the selection clear the header, those in front uncover its face.
        val index = order.indexOf(open)
        return if (slot < index) {
            slotY(slot) - (slotY(index) - scroll - metrics.detailTop + metrics.cardH * .55f)
        } else {
            val edge = slotY(index + 1) - scroll
            // They are gone before reaching the bottom, so a shorter, calmer drop is enough.
            slotY(slot) + ((metrics.height - edge) * .7f).coerceAtLeast(metrics.cardH * .42f)
        }
    }

    private fun move(card: Int, velocity: Float? = null) {
        if (card == dragging) return
        val to = targetY(card)
        val visible = selected == null || selected == card
        val fadeSpeed = when {
            visible && card == selected -> 720f
            visible -> SHOW
            else -> HIDE
        }
        now { y[card].animateTo(to, spring(1f, MOVE, .5f), velocity ?: y[card].velocity) }
        now { presence[card].animateTo(if (visible) 1f else 0f, spring(1f, fadeSpeed, .002f)) }
    }

    private fun moveAll(card: Int? = null, velocity: Float? = null) {
        for (i in 0 until cards) if (i == card) move(i, velocity) else move(i)
    }

    fun resize(next: DeckMetrics) {
        if (next == metrics) return
        metrics = next
        scroll = scroll.coerceIn(0f, maxScroll)
        for (i in 0 until cards) {
            val position = y[i]
            val to = if (waiting) entryY(order.indexOf(i)) else targetY(i)
            // Late insets must not finish the launch spring. Keep its clock when
            // only the bottom inset changed, or retarget with the current speed.
            if (!waiting && position.isRunning) {
                if (position.targetValue != to) {
                    val speed = position.velocity
                    now { position.animateTo(to, spring(1f, MOVE, .5f), speed) }
                }
            } else if (position.value != to && i != dragging) {
                now { position.snapTo(to) }
            }
        }
    }

    private fun showDetail(reset: Boolean = false) {
        detailJob?.cancel()
        detailJob = now {
            if (reset) detail.snapTo(0f)
            detail.animateTo(1f, spring(1f, MOVE, .002f))
        }
    }

    /** Builds the hidden detail while the finger rests, so the opening animation does not have to. */
    fun prepare(card: Int) {
        if (selected == null && detail.value <= .001f) detailCard = card
    }

    /** Where the card sits on screen when the stack is at home. */
    fun homeTop(card: Int): Float = slotY(order.indexOf(card)) - scroll

    fun open(card: Int) {
        detailCard = card
        stopFling()
        // Fold any rubber-band overshoot into the card positions so nothing jumps.
        val rest = scroll.coerceIn(0f, maxScroll)
        val shift = rest - scroll
        if (shift != 0f) {
            scroll = rest
            for (i in 0 until cards) y[i] = Animatable(y[i].value + shift)
        }
        val changed = shown != card
        selected = card
        shown = card
        moveAll()
        now { openness.animateTo(1f, spring(1f, MOVE, .002f)) }
        showDetail(reset = changed)
    }

    /** Without a release velocity the card keeps the one it has, so closing mid-flight turns it round smoothly. */
    fun close(velocity: Float? = null) {
        val card = selected ?: return
        selected = null
        moveAll(card, velocity)
        now { openness.animateTo(0f, spring(1f, MOVE, .002f)) }
        detailJob?.cancel()
        detailJob = now { detail.animateTo(0f, spring(1f, 1400f, .002f)) }
    }

    /** Topmost visible card under the finger, at its current animated position. */
    fun hit(point: Offset): Int? {
        val m = metrics
        if (point.x < m.left || point.x > m.left + m.cardW) return null
        return order.asReversed().firstOrNull {
            val top = y[it].value - scroll
            presence[it].value > .5f && point.y >= top && point.y <= top + m.cardH
        }
    }

    // ---- interactive dismiss of the open card ----

    val headerProgress get() = openness.value

    /**
     * What the detail panel shows. It is gated by the opening itself, not by a timer, so it
     * comes in while the card is settling and reverses with it. Once open the gate is 1.
     */
    val detailAlpha: Float
        get() {
            val t = ((openness.value - .45f) / .5f).coerceIn(0f, 1f)
            return detail.value.coerceIn(0f, 1f) * t * t * (3f - 2f * t)
        }

    private var grabY = 0f
    private var grabDetail = 0f

    fun contains(card: Int, point: Offset): Boolean {
        val m = metrics
        val top = y[card].value - scroll
        return point.x >= m.left && point.x <= m.left + m.cardW && point.y >= top && point.y <= top + m.cardH
    }

    /** Freezes the card (and the detail fade) under the finger, effective this frame. */
    fun catchCard(card: Int): Float {
        val at = y[card].value
        // A fresh Animatable takes the value at once; snapTo would wait for the running spring.
        y[card] = Animatable(at)
        detailJob?.cancel()
        grabY = at
        grabDetail = detail.value
        return at
    }

    fun pull(card: Int, base: Float, dy: Float) {
        if (card != selected) return
        val rest = metrics.detailTop + scroll
        // Downwards the card follows the finger without limit; only above its rest does it resist.
        val raw = base + dy
        // The stack stays away while the card is held; it returns only once a release closes it.
        val at = if (raw < rest) rest - rubber(rest - raw, metrics.height * .25f) else raw
        now { y[card].snapTo(at) }
        detailJob?.cancel()
        val fade = (grabDetail - (at - grabY) / (120f * metrics.density)).coerceIn(0f, 1f)
        detailJob = now { detail.snapTo(fade) }
    }

    fun cancelPull(card: Int) {
        if (selected != card) return
        moveAll(card, 0f)
        now { openness.animateTo(1f, spring(1f, MOVE, .002f)) }
        showDetail()
    }

    fun endPull(card: Int, velocity: Float) {
        if (card != selected) return
        val d = metrics.density
        // The finger's own travel, not how far the card still was from the top when caught.
        val pulled = y[card].value - grabY
        val dismiss = (velocity > 900f * d && pulled > 0f) || (pulled > 100f * d && velocity > -200f * d)
        val speed = velocity.coerceIn(-2300f * d, 2300f * d)
        if (dismiss) close(speed) else {
            moveAll(card, speed)
            now { openness.animateTo(1f, spring(1f, MOVE, .002f)) }
            showDetail()
        }
    }

    // ---- scrolling ----

    /** Returns true when the touch stopped a fast fling, so it must not count as a tap. */
    fun stopFling(): Boolean {
        val fast = flingJob?.isActive == true && abs(flingSpeed) > 120f * metrics.density
        flingJob?.cancel()
        flingSpeed = 0f
        return fast
    }

    fun startScroll() {
        val h = metrics.height
        val max = maxScroll
        rawScroll = when {
            scroll < 0f -> -unrubber(-scroll, h)
            scroll > max -> max + unrubber(scroll - max, h)
            else -> scroll
        }
    }

    fun scrollBy(delta: Float) {
        rawScroll += delta
        val h = metrics.height
        val max = maxScroll
        scroll = when {
            rawScroll < 0f -> -rubber(-rawScroll, h)
            rawScroll > max -> max + rubber(rawScroll - max, h)
            else -> rawScroll
        }
    }

    fun fling(velocity: Float) {
        flingJob?.cancel()
        flingJob = scope.launch {
            val max = maxScroll
            var speed = velocity
            if (scroll in 0f..max) {
                AnimationState(scroll, speed).animateDecay(exponentialDecay(frictionMultiplier = .48f)) {
                    scroll = value
                    speed = this.velocity
                    flingSpeed = speed
                    if (value < 0f || value > max) cancelAnimation()
                }
            }
            if (scroll < 0f || scroll > max) {
                animate(scroll, scroll.coerceIn(0f, max), speed, spring(1f, 200f, .5f)) { v, s ->
                    scroll = v
                    flingSpeed = s
                }
            }
        }
    }

    // ---- reordering ----

    private var grabTop = 0f
    private var grabDy = 0f

    fun lift(card: Int) {
        stopFling()
        dragging = card
        now { y[card].stop() }
        grabTop = y[card].value - scroll
        grabDy = 0f
    }

    /** Returns true when the card moved to a new slot. */
    fun drag(dy: Float): Boolean {
        grabDy = dy
        return place()
    }

    private fun place(): Boolean {
        val card = dragging ?: return false
        val at = grabTop + grabDy + scroll
        now { y[card].snapTo(at) }
        val slot = ((at - metrics.stackTop) / metrics.strip).roundToInt().coerceIn(0, cards - 1)
        val from = order.indexOf(card)
        if (slot == from) return false
        order.removeAt(from)
        order.add(slot, card)
        // Only displaced slots need a new target while sorting.
        for (i in minOf(from, slot)..maxOf(from, slot)) move(order[i])
        return true
    }

    /** Called every frame while dragging; scrolls when the finger rests near an edge. */
    fun autoScroll(fingerY: Float, seconds: Float): Boolean {
        val zone = 110f * metrics.density
        val depth = when {
            fingerY < metrics.stackTop + zone * .5f -> -((metrics.stackTop + zone * .5f - fingerY) / zone)
            fingerY > metrics.height - zone -> (fingerY - (metrics.height - zone)) / zone
            else -> 0f
        }.coerceIn(-1f, 1f)
        if (depth == 0f) return false
        val next = (scroll + depth * 600f * metrics.density * seconds).coerceIn(0f, maxScroll)
        if (next == scroll) return false
        scroll = next
        return place()
    }

    var onOrderSaved: ((List<Int>) -> Unit)? = null
    var onAssets: (() -> Unit)? = null
    var busy: () -> Boolean = { false }
    fun drop(velocity: Float) {
        val card = dragging ?: return
        dragging = null
        val cap = metrics.strip * 5f
        move(card, velocity.coerceIn(-cap, cap))
        onOrderSaved?.invoke(order.toList())
    }
}

/** Subtract slop once, without a discontinuity when the drag reverses. */
internal fun dragDistance(dy: Float, slop: Float): Float =
    dy - dy.coerceIn(-slop, slop)
