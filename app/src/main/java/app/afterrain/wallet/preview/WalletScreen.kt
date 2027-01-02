package app.afterrain.wallet.preview

import android.graphics.Bitmap
import android.os.Build
import app.afterrain.wallet.MainActivity
import app.afterrain.wallet.Card
import app.afterrain.wallet.money
import app.afterrain.wallet.Totals
import app.afterrain.wallet.dayName
import app.afterrain.wallet.savings
import app.afterrain.wallet.assetBreakdown
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private class Palette(val page: Color, val group: Color, val ink: Color, val dim: Color, val glass: Color)

private val lightPalette = Palette(Color(0xFFF2F2F7), Color.White, Color(0xFF000000),
    Color(0xFF8A8A8E), Color.White.copy(alpha = .55f))
private val darkPalette = Palette(Color(0xFF000000), Color(0xFF1C1C1E), Color.White,
    Color(0xFF8E8E93), Color(0xFF2C2C2E).copy(alpha = .55f))

@Composable
fun WalletScreen(host: MainActivity) {
    val cards = host.cards
    if(!host.loaded){
        Box(Modifier.fillMaxSize(), contentAlignment=Alignment.Center){
            if(host.failed) Link("读取失败，选择备份恢复", Color(0xff328aff)){host.pick(21)}
        }
        return
    }
    val colors = if (isSystemInDarkTheme()) darkPalette else lightPalette
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density).toFloat()
    val bottom = WindowInsets.navigationBars.getBottom(density).toFloat()

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.page)) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val d = density.density
        val cardW = width - 32f * d
        val metrics = DeckMetrics(
            height = height, left = 16f * d, cardW = cardW, cardH = cardW / 1.586f,
            strip = cardW * .148f, stackTop = top + 198f * d, detailTop = top + 68f * d,
            bottom = bottom + 16f * d, density = d,
        )
        val scope = rememberCoroutineScope()
        val state = remember { DeckState(cards.size, scope, metrics, entrance = host.takeEntrance()).apply {
            onOrderSaved = host::persistOrder
            onAssets = { host.assetBreakdown() }
            busy = { host.saving }
        } }
        LaunchedEffect(metrics) { state.resize(metrics) }
        val faceSize = metrics.faceSize()
        LaunchedEffect(cards, faceSize) {
            val visible = cards.indices.count { metrics.stackTop + it * metrics.strip < metrics.height }
            host.deckFaces.preload(state.order.map { cards[it].src }, visible, faceSize)
        }
        LaunchedEffect(state) {
            val faces = state.entering()
            if (faces.isEmpty()) return@LaunchedEffect
            // Show the title first and give the visible faces a moment to decode, but never stall on them.
            withFrameNanos { }
            kotlinx.coroutines.withTimeoutOrNull(250) {
                while (faces.any { host.deckFaces.peek(cards[it].src, faceSize) == null }) withFrameNanos { }
            }
            state.enter()
        }
        DeckEffects(state)

        val backdrop = rememberLayerBackdrop()
        val haptic = LocalHapticFeedback.current

        Box(
            Modifier.fillMaxSize()
                .layerBackdrop(backdrop)
                .background(colors.page)
                .pointerInput(state) { deckGestures(state, scope, haptic) }
        ) {
            Summary(state, cards, colors)
            cards.forEachIndexed { id, card -> DeckCard(host, state, id, card, colors.page) }
        }

        // Fade under the status bar so scrolled cards do not collide with it.
        Box(Modifier.fillMaxWidth().height(with(density) { (top + 40f * d).toDp() })
            .background(Brush.verticalGradient(listOf(colors.page, colors.page.copy(alpha = 0f)))))

        if(cards.isEmpty()) Welcome(host, colors) else DetailPanel(host, state, colors)
        TopBar(host, state, backdrop, colors)
    }
}

/** Reads what changes on every open and close, so that the whole screen does not recompose for it. */
@Composable
private fun DeckEffects(state: DeckState) {
    BackHandler(enabled = state.selected != null) { state.close() }
}

@Composable
private fun DeckCard(host: MainActivity, state: DeckState, id: Int, card: Card, page: Color) {
    val density = LocalDensity.current
    val m = state.metrics
    val lifted = state.dragging == id
    // Position and opacity change every frame. Adjacency only changes on selection or reorder.
    val adjacent by remember(state,id) {
        derivedStateOf { abs(state.order.indexOf(id) - state.order.indexOf(state.shown)) == 1 }
    }
    val lift = animateFloatAsState(if (lifted) 1f else 0f, spring(1f, 500f), label = "lift")
    val z = when {
        lifted -> 200f
        else -> state.order.indexOf(id).toFloat()
    }
    val shape = remember { androidx.compose.foundation.shape.RoundedCornerShape(12.dp) }
    Box(
        Modifier
            .zIndex(z)
            .padding(start = 16.dp)
            .size(with(density) { m.cardW.toDp() }, with(density) { m.cardH.toDp() })
            .graphicsLayer {
                val p = state.presence[id].value.coerceIn(0f, 1f)
                translationY = state.y[id].value - state.scroll
                alpha = layerAlpha(p)
                val s = 1f + .012f * lift.value
                scaleX = s
                scaleY = s
                // Bound GPU blur to the two edges next to the active card. Keep the wash on all cards.
                renderEffect = if (p < 1f && adjacent && translationY < m.height && translationY + m.cardH > 0f && p > .01f)
                    softBlur((1f - p) * CARD_BLUR.toPx()) else null
            }
    ) {
        CardFace(host, state, id, card, shape, if (lifted) 18 else 6, page) {
            val p = state.presence[id].value.coerceIn(0f, 1f)
            val a = layerAlpha(p)
            if (a > 0f) 1f - p / a else 0f
        }
    }
}

/*
 * Overlapping cards that are each translucent show one another through, which shimmers while
 * they move. So a fading card stays opaque and is washed toward the page colour instead (the
 * same look as fading the stack as one group); only the faint tail uses layer opacity.
 */
private const val SOLID = .35f
private fun layerAlpha(p: Float) = (p / SOLID).coerceIn(0f, 1f)
private val CARD_BLUR = 8.dp

@Composable
private fun CardFace(host: MainActivity, state: DeckState, id: Int, card: Card, shape: Shape, elevation: Int, page: Color, wash: () -> Float) {
    Box(
        Modifier.fillMaxSize()
            .shadow(elevation.dp, shape, clip = false)
            .clip(shape)
            .background(Color(0xff243552))
    ) {
        val near by remember(state,id) { derivedStateOf {
            val m=state.metrics
            val top=state.y[id].value-state.scroll
            val range = -2*m.cardH..m.height+m.cardH
            state.selected==id || top in range || state.homeTop(id) in range
        } }
        val size = state.metrics.faceSize()
        if (near) key(card.src, size) {
            // A card just saved shows its ordinary bitmap until the GPU copy is ready.
            val picture by produceState<Bitmap?>(host.deckFaces.peek(card.src, size) ?: host.pictures.get(card.src)) {
                value = host.deckFaces.load(card.src, size) ?: value
            }
            picture?.let {
                val image = remember(it) { it.asImageBitmap() }
                Image(image, card.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        if (!card.printed) BasicText(card.name,Modifier.padding(16.dp,12.dp),maxLines=1,
            overflow=TextOverflow.Ellipsis,style=TextStyle(Color.White,17.sp,FontWeight.Bold,
                shadow=Shadow(Color.Black.copy(alpha=.55f),Offset(0f,1f),5f)))
        Box(Modifier.matchParentSize().graphicsLayer {
            alpha = wash().coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.background(page))
    }
}

private val blurs = arrayOfNulls<BlurEffect>(33)

private fun softBlur(radius: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < 31) return null
    val step = (radius / 1.5f).roundToInt().coerceIn(0, blurs.lastIndex)
    if (step == 0) return null
    return blurs[step] ?: BlurEffect(step * 1.5f, step * 1.5f, TileMode.Decal).also { blurs[step] = it }
}

private enum class First { TAP, MOVE, CANCEL }

/** How long a still finger rests on the open card before it counts as holding it. */
private const val CATCH_AFTER = 150L

/** Follows one finger until it lifts. Returns false when the gesture was cancelled. */
private suspend fun AwaitPointerEventScope.follow(
    id: PointerId, tracker: VelocityTracker, onMove: (Offset) -> Unit,
): Boolean {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return false
        tracker.addPosition(change.uptimeMillis, change.position)
        if (!change.pressed) return !change.isConsumed
        onMove(change.position)
        change.consume()
    }
}

private suspend fun PointerInputScope.deckGestures(state: DeckState, scope: CoroutineScope, haptic: HapticFeedback) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if(state.busy()) return@awaitEachGesture
        val stoppedFling = state.stopFling()
        val card = state.hit(down.position)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        val slop = viewConfiguration.touchSlop

        val open = state.selected
        if (open != null) {
            if (!state.contains(open, down.position)) {
                if (card == null || card == open) return@awaitEachGesture
                // Another card is still visible mid-transition: a tap switches to it.
                var moved = false
                val ok = follow(down.id, tracker) { if ((it - down.position).getDistance() > slop) moved = true }
                if (ok && !moved) state.open(card)
                return@awaitEachGesture
            }
            // A tap must not stop a card in flight: stopped on touch-down, it stood there for as long
            // as the finger did and only then set off to close. It is caught once the finger drags it,
            // or rests long enough to mean holding it.
            var base: Float? = null
            fun grab() = base ?: state.catchCard(open).also { base = it }
            var moved = false
            var outsideTap = false
            val track: (Offset) -> Unit = {
                val dy = it.y - down.position.y
                if ((it - down.position).getDistance() > slop) outsideTap = true
                if (!moved && abs(dy) > slop) moved = true
                if (moved) state.pull(open, grab(), dragDistance(dy, slop))
            }
            var lifted = withTimeoutOrNull(CATCH_AFTER) { follow(down.id, tracker, track) }
            if (lifted == null) {
                grab()
                lifted = follow(down.id, tracker, track)
            }
            val ok: Boolean = lifted
            val last = currentEvent.changes.firstOrNull { it.id == down.id }
            val held = (last?.uptimeMillis ?: down.uptimeMillis) - down.uptimeMillis
            // The lifting event can carry the whole travel when no move event came before it.
            if (ok && last != null) {
                if ((last.position - down.position).getDistance() > slop) outsideTap = true
                if (abs(last.position.y - down.position.y) > slop) moved = true
            }
            val tap = ok && !outsideTap
            when {
                moved && !ok -> state.cancelPull(open)
                moved -> {
                    if (last != null) {
                        state.pull(open, grab(), dragDistance(last.position.y - down.position.y, slop))
                    }
                    state.endPull(open, tracker.calculateVelocity().y)
                }
                tap && card != null && card != open -> state.open(card)
                // Holding the card and letting go keeps it open; only a tap closes it.
                tap && held < viewConfiguration.longPressTimeoutMillis -> state.close()
                // A card that was never caught is still on its way and needs nothing.
                else -> if (base != null) state.cancelPull(open)
            }
            return@awaitEachGesture
        }

        // A tap usually rests longer than this and a swipe has moved by then.
        val warm: Job? = if (card != null && !stoppedFling) scope.launch {
            delay(40)
            state.prepare(card)
        } else null
        var movedAt = down.position
        val first = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var result: First? = null
            while (result == null) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    result = First.CANCEL
                } else {
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        result = if (change.isConsumed) First.CANCEL else First.TAP
                    } else if ((change.position - down.position).getDistance() > slop) {
                        movedAt = change.position
                        result = First.MOVE
                    }
                }
            }
            result
        }

        warm?.cancel()

        if (first == First.TAP) {
            val m=state.metrics
            val gap=m.stackTop-down.position.y-state.scroll
            if (card != null && !stoppedFling) state.open(card)
            else if(!stoppedFling && gap in (42f*m.density)..(130f*m.density)) state.onAssets?.invoke()
            else state.fling(0f)
        } else if (first == null && card != null) {
            // Long press: reorder. Take the card under the finger now, in case the stack was still rising.
            state.lift(state.hit(down.position) ?: card)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            var finger = down.position.y
            val edge: Job = scope.launch {
                var before = withFrameNanos { it }
                while (true) {
                    val time = withFrameNanos { it }
                    if (abs(finger - down.position.y) > slop && state.autoScroll(finger, (time - before) / 1_000_000_000f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    before = time
                }
            }
            try {
                follow(down.id, tracker) {
                    finger = it.y
                    if (state.drag(it.y - down.position.y)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            } finally {
                edge.cancel()
                state.drop(tracker.calculateVelocity().y)
            }
        } else if (first != First.CANCEL) {
            var last = movedAt.y
            state.startScroll()
            state.scrollBy(dragDistance(down.position.y - last, slop))
            follow(down.id, tracker) {
                state.scrollBy(last - it.y)
                last = it.y
            }
            state.fling(-tracker.calculateVelocity().y)
        }
    }
}

@Composable
private fun TopBar(host: MainActivity, state: DeckState, backdrop: LayerBackdrop, colors: Palette) {
    // Nothing is composed while a card moves. A hidden control is parked above the screen,
    // so it draws nothing and takes no taps.
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 16.dp)) {
        BasicText("钱包", Modifier.align(Alignment.CenterStart).graphicsLayer {
            val gone = (state.scroll / 32.dp.toPx()).coerceIn(0f, 1f)
            alpha = (1f - 2f * state.headerProgress).coerceIn(0f, 1f) * (1f - gone)
        }, style = TextStyle(colors.ink, 32.sp, FontWeight.Bold))
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 54.dp).graphicsLayer {
            val h = state.headerProgress
            alpha = (1f - 2f * h).coerceIn(0f, 1f)
            translationY = if (h < .99f) 0f else -PARKED.toPx()
        }) {
            GlassButton(backdrop, colors, Icon.PLUS) { if(state.selected==null && state.dragging==null)host.addCard() }
        }
        Box(Modifier.align(Alignment.CenterStart).graphicsLayer {
            val h = state.headerProgress
            alpha = h.coerceIn(0f, 1f)
            translationY = if (h > .01f) 0f else -PARKED.toPx()
        }) {
            GlassButton(backdrop, colors, Icon.CLOSE) { state.close() }
        }
        Box(Modifier.align(Alignment.CenterEnd)) { GlassButton(backdrop, colors, Icon.MORE) {
            if(!host.saving && state.dragging==null) state.selected?.let{host.options(it)} ?: host.tools()
        } }
    }
}

private val PARKED = 400.dp

private enum class Icon { PLUS, CLOSE, MORE }

@Composable
private fun GlassButton(backdrop: LayerBackdrop, colors: Palette, icon: Icon, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press = animateFloatAsState(if (pressed) 1f else 0f, spring(1f, 900f), label = "press")
    Box(
        Modifier.size(44.dp)
            .graphicsLayer {
                val s = 1f - .06f * press.value
                scaleX = s
                scaleY = s
                shape = androidx.compose.foundation.shape.CircleShape
                clip = true
            }
            .drawBackdrop(
                backdrop = backdrop,
                shape = { androidx.compose.foundation.shape.CircleShape },
                shadow = null,
                effects = {
                    blur(5.dp.toPx())
                    lens(10.dp.toPx(), 16.dp.toPx())
                },
                onDrawSurface = { drawRect(colors.glass) }
            )
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .drawBehind {
                val c = center
                val r = 7.dp.toPx()
                val w = 2.dp.toPx()
                val ink = colors.ink
                when (icon) {
                    Icon.PLUS -> {
                        drawLine(ink, c - Offset(r, 0f), c + Offset(r, 0f), w, StrokeCap.Round)
                        drawLine(ink, c - Offset(0f, r), c + Offset(0f, r), w, StrokeCap.Round)
                    }
                    Icon.CLOSE -> {
                        drawLine(ink, c + Offset(-r * .8f, -r * .8f), c + Offset(r * .8f, r * .8f), w, StrokeCap.Round)
                        drawLine(ink, c + Offset(-r * .8f, r * .8f), c + Offset(r * .8f, -r * .8f), w, StrokeCap.Round)
                    }
                    Icon.MORE -> for (i in -1..1) drawCircle(ink, w, c + Offset(i * r, 0f))
                }
            }
    )
}

private val blue = Color(0xff2788f5)

@Composable
private fun Link(label:String,tint:Color,click:()->Unit){
    BasicText(label,Modifier.clickable(interactionSource=remember{MutableInteractionSource()},indication=null,onClick=click)
        .padding(horizontal=10.dp,vertical=13.dp),style=TextStyle(tint,16.sp,FontWeight.SemiBold))
}

@Composable
private fun Welcome(host:MainActivity,colors:Palette){
    // Below the net worth block, which an empty wallet shows as well.
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=188.dp).verticalScroll(rememberScrollState()).padding(horizontal=28.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Box(Modifier.size(146.dp,105.dp)){
            listOf(0xffd79642,0xff47a99f,0xff3265bd).forEachIndexed{i,c->
                Box(Modifier.offset(y=(i*14).dp).size(146.dp,78.dp).background(Color(c),RoundedRectangle(12.dp))){
                    if(i==2) Canvas(Modifier.fillMaxSize()){
                        drawCircle(Color.White.copy(.1f),size.width*.18f,Offset(size.width*.72f,size.height*.48f))
                        drawCircle(Color.White.copy(.13f),size.width*.13f,Offset(size.width*.57f,size.height*.55f))
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        BasicText("添加第一张卡片",style=TextStyle(colors.ink,23.sp,FontWeight.Bold))
        BasicText("自选卡面，记录余额和每一笔收支",Modifier.padding(vertical=12.dp),style=TextStyle(colors.dim,14.sp))
        Box(Modifier.padding(top=12.dp).background(blue,RoundedRectangle(26.dp)).clickable{host.addCard()}.padding(42.dp,14.dp)){
            BasicText("添加卡片",style=TextStyle(Color.White,17.sp,FontWeight.Bold))
        }
        Link("从备份恢复",blue){host.pick(21)}
    }
}

@Composable
private fun Summary(state:DeckState,cards:List<Card>,colors:Palette){
    val today=LocalDate.now()
    val totals=remember(cards,today){Totals(cards,today)}
    val tint=when{totals.change<0->Color(0xff22af65);totals.change>0->Color(0xffff5045);else->colors.dim}
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).graphicsLayer{
        translationY=state.metrics.stackTop-130.dp.toPx()-state.scroll
        alpha=(1f-2.5f*state.headerProgress).coerceIn(0f,1f)
    }){
        Row(Modifier.fillMaxWidth().height(88.dp).background(colors.group,RoundedRectangle(15.dp)).padding(horizontal=14.dp),
            verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                BasicText("净资产",style=TextStyle(colors.dim,13.sp))
                val balance=money(totals.total).removePrefix("¥")
                BasicText(balance+"  CNY",style=TextStyle(colors.ink,if(balance.length>11)16.sp else 21.sp,FontWeight.Bold),maxLines=1)
                BasicText("今日  "+totals.deltaText(),style=TextStyle(tint,12.sp,FontWeight.Medium),maxLines=1)
            }
            Canvas(Modifier.size(62.dp,30.dp)){
                val values=totals.trend
                val lo=values.min();val span=values.max()-lo
                val path=Path()
                values.forEachIndexed{i,y->
                    val px=size.width*i/7f
                    val py=if(span==0L)size.height/2 else size.height*(.92f-.84f*(y-lo)/span)
                    if(i==0)path.moveTo(px,py) else path.lineTo(px,py)
                }
                drawPath(path,tint,style=androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx(),join=StrokeJoin.Round))
            }
            BasicText("  ›",style=TextStyle(colors.dim,19.sp))
        }
        Row(Modifier.height(42.dp).fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            BasicText("流动资金",Modifier.weight(1f),style=TextStyle(colors.dim,13.sp,FontWeight.SemiBold))
            BasicText(money(totals.cash),style=TextStyle(colors.dim,14.sp,FontWeight.SemiBold))
        }
    }
}

@Composable
private fun DetailPanel(host:MainActivity,state:DeckState,colors:Palette){
    val m=state.metrics
    val id=state.detailCard
    val card=host.cards[id]
    val entries=remember(card.log){card.log.withIndex().sortedByDescending{it.value.date}}
    val months=remember(entries){entries.map{it.value.date.take(7)}.distinct()}
    var filter by remember(id,months){mutableStateOf("")}
    val data=remember(entries,filter){if(filter.isBlank())entries else entries.filter{it.value.date.startsWith(filter)}}
    val scroll=rememberLazyListState()
    LaunchedEffect(id,filter,state.selected){ if(state.selected!=null || state.detailAlpha<=.001f)scroll.scrollToItem(0) }
    val active=state.selected==id && !host.saving
    // Checked at click time and kept as one instance, so opening or closing does not rebuild the rows.
    val act:(()->Unit)->Unit=remember(host,state,id){ { block->
        if(state.selected==id && !host.saving && state.detailAlpha>.85f)block()
    } }
    LazyColumn(Modifier.fillMaxSize()
        .padding(top=with(LocalDensity.current){(m.detailTop+m.cardH).toDp()}+14.dp)
        .graphicsLayer{
            val p=state.detailAlpha
            alpha=p
            compositingStrategy=CompositingStrategy.ModulateAlpha
            translationY=if(p<=.001f)m.height else state.y[id].value-state.scroll-m.detailTop+(1f-p)*12.dp.toPx()
        }.padding(horizontal=16.dp).navigationBarsPadding(),state=scroll,userScrollEnabled=active,
        contentPadding=PaddingValues(bottom=40.dp)){
        item{
            Row(Modifier.fillMaxWidth().background(colors.group,RoundedRectangle(18.dp)).padding(16.dp,12.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    BasicText("余额",style=TextStyle(colors.dim,14.sp))
                    BasicText(money(card.bal),style=TextStyle(colors.ink,if(abs(card.bal)>99999999)18.sp else 26.sp,FontWeight.Bold))
                }
                Box(Modifier.background(colors.ink,RoundedRectangle(21.dp)).clickable{act{host.transaction(id)}}.padding(18.dp,10.dp)){
                    BasicText("记账",style=TextStyle(colors.page,15.sp,FontWeight.SemiBold))
                }
            }
        }
        if(card.kind=="银行卡"||card.deposits.isNotEmpty())item{
            val next=card.deposits.filterNot{it.closed}.minByOrNull{it.due}
            Row(Modifier.fillMaxWidth().padding(top=10.dp).clip(RoundedRectangle(16.dp)).background(colors.group)
                .clickable{act{host.savings(id)}}.padding(16.dp,15.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    BasicText("定期存款",style=TextStyle(colors.ink,16.sp,FontWeight.Medium))
                    if(next!=null)BasicText(next.status(LocalDate.now()),style=TextStyle(colors.dim,12.sp))
                }
                BasicText((if(next==null)"查看" else money(card.principal))+"  ›",style=TextStyle(blue,15.sp,FontWeight.SemiBold))
            }
        }
        item{
            Row(Modifier.fillMaxWidth().height(56.dp),verticalAlignment=Alignment.CenterVertically){
                BasicText("交易记录",Modifier.weight(1f),style=TextStyle(colors.ink,19.sp,FontWeight.Bold))
                if(months.size>1)Link(filter.ifBlank{"全部月份"},blue){act{
                    val choices=listOf("全部月份")+months
                    android.app.AlertDialog.Builder(host).setItems(choices.toTypedArray()){_,i->filter=if(i==0)"" else choices[i]}.show()
                }}
            }
        }
        if(data.isEmpty())item{
            Box(Modifier.fillMaxWidth().height(80.dp).background(colors.group,RoundedRectangle(16.dp)),contentAlignment=Alignment.Center){
                BasicText("暂无交易记录",style=TextStyle(colors.dim,15.sp))
            }
        }
        items(data.size){index->
            val (j,t)=data[index]
            val r1=if(index==0)17.dp else 0.dp
            val r2=if(index==data.lastIndex)17.dp else 0.dp
            Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(r1,r1,r2,r2)).background(colors.group).clickable{act{host.transaction(id,j)}}){
                Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f).padding(end=10.dp)){
                        BasicText(t.note.ifBlank{if(t.n>0)"收入" else "支出"},maxLines=1,overflow=TextOverflow.Ellipsis,style=TextStyle(colors.ink,16.sp,FontWeight.Medium))
                        BasicText(dayName(t.date)+if(t.apply)"" else " · 仅记录",style=TextStyle(colors.dim,13.sp))
                    }
                    BasicText((if(t.n>0)"+" else "")+money(t.n),style=TextStyle(if(t.n>0)Color(0xff26ad66) else colors.ink,16.sp,FontWeight.SemiBold))
                }
                if(index<data.lastIndex) Spacer(Modifier.padding(start=16.dp).fillMaxWidth().height(.5.dp).background(colors.dim.copy(alpha=.25f)))
            }
        }
        if(data.isNotEmpty())item{
            val totals=remember(data){"收入 "+money(data.sumOf{maxOf(0L,it.value.n)})+"     支出 "+money(data.sumOf{maxOf(0L,-it.value.n)})}
            BasicText(totals,Modifier.padding(vertical=12.dp),style=TextStyle(colors.dim,13.sp))
        }
    }
}
