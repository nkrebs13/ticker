import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nkrebs13.ticker.Ticker
import kotlinx.coroutines.delay
import kotlin.random.Random

@Composable
fun App() {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    CompositionLocalProvider(LocalColors provides colors) {
        Box(Modifier.fillMaxSize().background(colors.background), Alignment.Center) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .safeDrawingPadding()
                    .padding(24.dp)
                    .widthIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Price()
                Followers()
                Timer()
                Quantity()
            }
        }
    }
}

/** A price that flashes green or red, without recomposing. */
@Composable
private fun Price() {
    val colors = LocalColors.current
    var cents by remember { mutableIntStateOf(99_412) }
    var trend by remember { mutableStateOf(colors.text) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(600, 2_400))
            val change = Random.nextInt(-400, 480)
            cents += change
            trend = if (change < 0) colors.down else colors.up
            delay(500)
            trend = colors.text
        }
    }
    val color = animateColorAsState(trend, tween(400))
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ticker(
            text = "$" + cents.toString().dropLast(2).grouped() + "." + cents.toString().takeLast(2),
            style = TextStyle(fontSize = 64.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
            color = { color.value },
        )
    }
}

/** `999K` to `1.0M` is up, which only the value knows. */
@Composable
private fun Followers() {
    var followers by remember { mutableIntStateOf(998_700) }
    Card("Followers") {
        Ticker(value = followers, format = ::compact, style = cardStyle())
        Buttons(onLess = { followers -= 600 }, onMore = { followers += 600 })
    }
}

@Composable
private fun Timer() {
    var seconds by remember { mutableIntStateOf(3_605) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            seconds = if (seconds == 0) 3_605 else seconds - 1
        }
    }
    Card("Time left") { Ticker(text = clock(seconds), style = cardStyle()) }
}

@Composable
private fun Quantity() {
    var quantity by remember { mutableIntStateOf(9) }
    Card("Quantity") {
        Ticker(text = "$quantity", style = cardStyle())
        Buttons(onLess = { quantity-- }, onMore = { quantity++ })
    }
}

@Composable
private fun Card(label: String, content: @Composable () -> Unit) {
    val colors = LocalColors.current
    Row(
        Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(20.dp)).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BasicText(label, Modifier.weight(1f), TextStyle(colors.secondary, 16.sp))
        content()
    }
}

@Composable
private fun Buttons(onLess: () -> Unit, onMore: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button("−", "Less", onLess)
        Button("+", "More", onMore)
    }
}

@Composable
private fun Button(symbol: String, label: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(colors.background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        BasicText(symbol, style = TextStyle(colors.text, 20.sp))
    }
}

@Composable
private fun cardStyle() = TextStyle(LocalColors.current.text, 28.sp, FontWeight.Medium)

private class Colors(
    val background: Color,
    val card: Color,
    val text: Color,
    val secondary: Color,
    val up: Color,
    val down: Color,
)

private val LightColors =
    Colors(
        background = Color(0xFFFFFFFF),
        card = Color(0xFFF4F4F5),
        text = Color(0xFF18181B),
        secondary = Color(0xFF71717A),
        up = Color(0xFF16A34A),
        down = Color(0xFFDC2626),
    )

private val DarkColors =
    Colors(
        background = Color(0xFF09090B),
        card = Color(0xFF18181B),
        text = Color(0xFFFAFAFA),
        secondary = Color(0xFFA1A1AA),
        up = Color(0xFF4ADE80),
        down = Color(0xFFF87171),
    )

private val LocalColors = staticCompositionLocalOf { LightColors }

private fun String.grouped() = reversed().chunked(3).joinToString(",").reversed()

private fun compact(value: Int) =
    if (value < 1_000_000) "${value / 1_000}K" else "${value / 1_000_000}.${value / 100_000 % 10}M"

private fun clock(seconds: Int): String {
    val (hours, minutes) = seconds / 3_600 to seconds / 60 % 60
    val rest = (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$rest" else "$minutes:$rest"
}
