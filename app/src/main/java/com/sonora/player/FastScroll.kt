package com.sonora.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LETTERS: List<Char> = listOf('#') + ('A'..'Z').toList()

/** Sceglie la lettera da raggiungere: quella toccata se esiste, altrimenti la più vicina dopo (o prima). */
private fun targetLetter(letter: Char, present: Set<Char>): Char? {
    val start = LETTERS.indexOf(letter).coerceAtLeast(0)
    for (i in start until LETTERS.size) if (LETTERS[i] in present) return LETTERS[i]
    for (i in start - 1 downTo 0) if (LETTERS[i] in present) return LETTERS[i]
    return null
}

/**
 * Lista con indice alfabetico a scomparsa sulla destra.
 * Un piccolo triangolo in alto a destra apre una finestrella con le lettere, che esce
 * verso sinistra e si richiude da sola dopo qualche secondo senza tocchi.
 * itemLetters contiene una lettera per ogni elemento, nello stesso ordine della lista
 * (gli elementi devono essere tutti quelli della lista, senza intestazioni davanti).
 */
@Composable
fun FastScrollLazyColumn(
    state: LazyListState,
    itemLetters: List<Char>,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val firstIndex = remember(itemLetters) {
        val m = HashMap<Char, Int>()
        itemLetters.forEachIndexed { i, c -> if (!m.containsKey(c)) m[c] = i }
        m
    }
    val scope = rememberCoroutineScope()
    var bubble by remember { mutableStateOf<Char?>(null) }
    var open by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    val showIndex = itemLetters.size >= 12

    // Si richiude da sola dopo qualche secondo senza tocchi sulle lettere.
    LaunchedEffect(open, touches, bubble) {
        if (open && bubble == null) {
            delay(4000)
            open = false
        }
    }

    Box(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(end = if (showIndex) 20.dp else 0.dp),
            content = content,
        )
        if (showIndex) {
            // Linguetta triangolare: ◀ per aprire, ▶ per chiudere.
            val tabColor = MaterialTheme.colorScheme.primary
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp)
                    .size(width = 20.dp, height = 34.dp)
                    .clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
                    .clickable {
                        open = !open
                        touches++
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(width = 9.dp, height = 14.dp)) {
                    val w = size.width
                    val h = size.height
                    val path = Path().apply {
                        if (open) {
                            moveTo(0f, 0f); lineTo(w, h / 2f); lineTo(0f, h)
                        } else {
                            moveTo(w, 0f); lineTo(0f, h / 2f); lineTo(w, h)
                        }
                        close()
                    }
                    drawPath(path, tabColor)
                }
            }
            AnimatedVisibility(
                visible = open,
                modifier = Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxHeight(0.88f).width(36.dp),
                ) {
                    AlphabetIndex(
                        present = firstIndex.keys,
                        onActive = {
                            bubble = it
                            touches++
                        },
                        onPick = { letter ->
                            val target = targetLetter(letter, firstIndex.keys)
                            val idx = target?.let { firstIndex[it] }
                            if (idx != null) scope.launch { state.scrollToItem(idx) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            bubble?.let { letter ->
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        letter.toString(),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun AlphabetIndex(
    present: Set<Char>,
    onActive: (Char?) -> Unit,
    onPick: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    val heightPx = remember { mutableFloatStateOf(1f) }
    val pickState = rememberUpdatedState(onPick)
    val activeState = rememberUpdatedState(onActive)
    val pick: (Float) -> Unit = { y ->
        val i = (y / heightPx.floatValue * LETTERS.size).toInt().coerceIn(0, LETTERS.size - 1)
        val l = LETTERS[i]
        activeState.value(l)
        pickState.value(l)
    }
    Column(
        modifier
            .padding(vertical = 8.dp)
            .onSizeChanged { heightPx.floatValue = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { o ->
                    pick(o.y)
                    tryAwaitRelease()
                    activeState.value(null)
                })
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { o -> pick(o.y) },
                    onDragEnd = { activeState.value(null) },
                    onDragCancel = { activeState.value(null) },
                ) { change, _ ->
                    change.consume()
                    pick(change.position.y)
                }
            },
    ) {
        LETTERS.forEach { l ->
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    l.toString(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (l in present) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                )
            }
        }
    }
}
