package com.bqsqwad.ai.seasonal

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** What falls across the screen during the season. Each app mixes its own set. */
enum class ParticleKind { SNOW, PETAL, HEART, STAR, CONFETTI }

private val Gold = Color(0xFFFFD54F)
private val ChristmasRed = Color(0xFFD32F2F)
private val PineGreen = Color(0xFF1B5E20)

/** A clock that ticks slowly most of the year and every second around midnight on New Year's Eve. */
@Composable
fun rememberSeasonClock(): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            val t = System.currentTimeMillis()
            now.longValue = t
            val toNewYear = SeasonalCalendar.nextNewYearMillis(t) - t
            val sinceNewYear = t - SeasonalCalendar.newYearStartMillis(SeasonalCalendar.yearOf(t))
            val wait = when {
                toNewYear <= 90_000L -> (toNewYear % 1000L) + 5L
                sinceNewYear in 0L..(SeasonalCalendar.CELEBRATION_MILLIS + 2_000L) -> 500L
                else -> 30_000L
            }
            delay(wait.coerceIn(20L, 30_000L))
        }
    }
    return now
}

/**
 * Put this last inside the app's root Box. It draws the falling snow or flowers, the New Year
 * countdown, the Happy New Year splash and the seasonal letter. It never takes taps or swipes
 * from the app, except the letter's own close button.
 */
@Composable
fun SeasonalLayer(modifier: Modifier = Modifier) {
    val now by rememberSeasonClock()
    val phase = SeasonalCalendar.phaseAt(now)
    if (phase == SeasonPhase.NONE) return
    val year = SeasonalCalendar.celebratedYear(now)
    Box(modifier.fillMaxSize()) {
        val kinds = if (SeasonalCalendar.isChristmasLook(phase)) SeasonalConfig.CHRISTMAS_PARTICLES
        else listOf(ParticleKind.CONFETTI, ParticleKind.STAR)
        SeasonalParticles(
            kinds = kinds,
            count = if (phase == SeasonPhase.CELEBRATION) 90 else SeasonalConfig.PARTICLE_COUNT,
            alpha = if (phase == SeasonPhase.CELEBRATION) 0.95f else 0.55f,
            modifier = Modifier.fillMaxSize()
        )
        if (phase == SeasonPhase.COUNTDOWN) {
            CountdownNumber(SeasonalCalendar.secondsToNewYear(now), year)
        }
        NewYearSplash(visible = phase == SeasonPhase.CELEBRATION, year = year)
        if (phase == SeasonPhase.CHRISTMAS || phase == SeasonPhase.NEW_YEAR) {
            SeasonalLetter(phase = phase, now = now)
        }
    }
}

private class Particle(
    var x: Float,
    var y: Float,
    var size: Float,
    var speed: Float,
    var sway: Float,
    var phase: Float,
    var rotation: Float,
    var spin: Float,
    var kind: ParticleKind,
    var color: Color,
)

private val confettiColors = listOf(Gold, Color(0xFFE91E63), Color(0xFF29B6F6), Color(0xFF66BB6A), Color(0xFFAB47BC), Color(0xFFFF7043))
private val petalColors = listOf(Color(0xFFF8BBD0), Color(0xFFF48FB1), Color(0xFFFFCDD2), Color(0xFFFFF59D), Color(0xFFE1BEE7))

private fun Particle.reset(random: Random, kinds: List<ParticleKind>, anywhere: Boolean) {
    kind = kinds[random.nextInt(kinds.size)]
    x = random.nextFloat()
    y = if (anywhere) random.nextFloat() else -0.05f - random.nextFloat() * 0.1f
    size = when (kind) {
        ParticleKind.SNOW -> 2f + random.nextFloat() * 4f
        ParticleKind.CONFETTI -> 4f + random.nextFloat() * 5f
        else -> 6f + random.nextFloat() * 7f
    }
    speed = 0.05f + random.nextFloat() * 0.09f
    sway = 0.01f + random.nextFloat() * 0.03f
    phase = random.nextFloat() * (2f * PI.toFloat())
    rotation = random.nextFloat() * 360f
    spin = (random.nextFloat() - 0.5f) * 140f
    color = when (kind) {
        ParticleKind.SNOW -> Color.White
        ParticleKind.PETAL -> petalColors[random.nextInt(petalColors.size)]
        ParticleKind.HEART -> if (random.nextBoolean()) Color(0xFFE53950) else Color(0xFFFF80AB)
        ParticleKind.STAR -> Gold
        ParticleKind.CONFETTI -> confettiColors[random.nextInt(confettiColors.size)]
    }
}

@Composable
fun SeasonalParticles(kinds: List<ParticleKind>, count: Int, alpha: Float, modifier: Modifier = Modifier) {
    val random = remember { Random(System.nanoTime()) }
    val particles = remember(kinds, count) {
        List(count) {
            Particle(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, kinds.first(), Color.White).apply { reset(random, kinds, anywhere = true) }
        }
    }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(particles) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 0f else ((t - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = t
                particles.forEach { p ->
                    p.y += p.speed * dt
                    p.phase += dt * 1.4f
                    p.rotation += p.spin * dt
                    if (p.y > 1.08f) p.reset(random, kinds, anywhere = false)
                }
                frame = t
            }
        }
    }
    Canvas(modifier.graphicsLayer { this.alpha = alpha }) {
        frame // read so the canvas redraws every frame without recomposing the app
        val density = this.density
        particles.forEach { p ->
            val cx = (p.x + sin(p.phase) * p.sway) * size.width
            val cy = p.y * size.height
            val s = p.size * density
            when (p.kind) {
                ParticleKind.SNOW -> {
                    drawCircle(Color.White.copy(alpha = 0.25f), radius = s * 1.8f, center = Offset(cx, cy))
                    drawCircle(p.color, radius = s, center = Offset(cx, cy))
                }
                ParticleKind.PETAL -> rotate(p.rotation, Offset(cx, cy)) {
                    drawOval(p.color, topLeft = Offset(cx - s, cy - s * 0.55f), size = Size(s * 2f, s * 1.1f))
                    drawCircle(Color(0xFFFFF176), radius = s * 0.22f, center = Offset(cx, cy))
                }
                ParticleKind.HEART -> rotate(p.rotation * 0.2f, Offset(cx, cy)) { drawHeart(cx, cy, s, p.color) }
                ParticleKind.STAR -> rotate(p.rotation, Offset(cx, cy)) { drawSparkle(cx, cy, s, p.color) }
                ParticleKind.CONFETTI -> rotate(p.rotation, Offset(cx, cy)) {
                    drawRect(p.color, topLeft = Offset(cx - s * 0.5f, cy - s), size = Size(s, s * 2f))
                }
            }
        }
    }
}

private fun DrawScope.drawHeart(cx: Float, cy: Float, s: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx, cy + s * 0.9f)
        cubicTo(cx - s * 1.4f, cy - s * 0.1f, cx - s * 0.7f, cy - s * 1.1f, cx, cy - s * 0.35f)
        cubicTo(cx + s * 0.7f, cy - s * 1.1f, cx + s * 1.4f, cy - s * 0.1f, cx, cy + s * 0.9f)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawSparkle(cx: Float, cy: Float, s: Float, color: Color) {
    val path = Path().apply {
        for (i in 0 until 8) {
            val r = if (i % 2 == 0) s else s * 0.32f
            val a = (i * PI / 4.0).toFloat()
            val px = cx + cos(a) * r
            val py = cy + sin(a) * r
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path, color)
}

/** Red Santa cap with a white trim and pom-pom. */
@Composable
fun SantaHat(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cap = Path().apply {
            moveTo(w * 0.06f, h * 0.80f)
            cubicTo(w * 0.12f, h * 0.30f, w * 0.48f, h * 0.02f, w * 0.86f, h * 0.20f)
            cubicTo(w * 0.70f, h * 0.36f, w * 0.80f, h * 0.60f, w * 0.94f, h * 0.80f)
            close()
        }
        drawPath(cap, Brush.verticalGradient(listOf(Color(0xFFEF5350), ChristmasRed, Color(0xFF8E0000))))
        drawRoundRect(Color.White, topLeft = Offset(0f, h * 0.70f), size = Size(w, h * 0.24f), cornerRadius = CornerRadius(h * 0.12f, h * 0.12f))
        drawCircle(Color.White, radius = w * 0.13f, center = Offset(w * 0.86f, h * 0.22f))
    }
}

/** Gold and purple party hat for the New Year season. */
@Composable
fun PartyHat(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cone = Path().apply {
            moveTo(w * 0.5f, h * 0.06f)
            lineTo(w * 0.86f, h * 0.86f)
            lineTo(w * 0.14f, h * 0.86f)
            close()
        }
        drawPath(cone, Brush.linearGradient(listOf(Color(0xFF7E57C2), Color(0xFF4527A0))))
        translate(0f, 0f) {
            drawLine(Gold, Offset(w * 0.30f, h * 0.55f), Offset(w * 0.62f, h * 0.38f), strokeWidth = w * 0.07f)
            drawLine(Gold, Offset(w * 0.22f, h * 0.76f), Offset(w * 0.76f, h * 0.62f), strokeWidth = w * 0.07f)
        }
        drawCircle(Gold, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.08f))
    }
}

/**
 * Wrap a place that shows the app's name to give it a Christmas cap (15 Dec – 31 Dec)
 * and a party hat (January – February). Outside the season it shows the content unchanged.
 */
@Composable
fun SeasonalCap(modifier: Modifier = Modifier, hatSize: Dp = 18.dp, content: @Composable () -> Unit) {
    val now by rememberSeasonClock()
    val phase = SeasonalCalendar.phaseAt(now)
    Box(modifier) {
        content()
        val hatModifier = Modifier
            .align(Alignment.TopStart)
            .offset(x = -(hatSize * 0.35f), y = -(hatSize * 0.6f))
            .size(hatSize)
            .rotate(-20f)
        when {
            SeasonalCalendar.isChristmasLook(phase) -> SantaHat(hatModifier)
            SeasonalCalendar.isNewYearLook(phase) -> PartyHat(hatModifier)
            else -> Unit
        }
    }
}

@Composable
private fun BoxScope.CountdownNumber(seconds: Int, year: Int) {
    val glow = TextStyle(shadow = Shadow(color = Color(0xCC000000), offset = Offset(0f, 4f), blurRadius = 18f))
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Countdown to $year",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            style = glow
        )
        key(seconds) {
            val pop = remember { Animatable(1.7f) }
            LaunchedEffect(Unit) { pop.animateTo(1f, tween(450)) }
            Text(
                seconds.coerceIn(1, SeasonalCalendar.COUNTDOWN_SECONDS).toString(),
                modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                color = Gold,
                fontSize = 128.sp,
                fontWeight = FontWeight.Black,
                style = glow
            )
        }
        Text(
            "${SeasonalConfig.APP_NAME} · Bq Sqwad Technologies",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 14.sp,
            style = glow
        )
    }
}

@Composable
private fun NewYearSplash(visible: Boolean, year: Int) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(900), label = "newYearSplash")
    if (alpha <= 0.01f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(Brush.verticalGradient(listOf(Color(0xE61A0B3D), Color(0xE6311B92), Color(0xE6000000)))),
        contentAlignment = Alignment.Center
    ) {
        SeasonalParticles(listOf(ParticleKind.CONFETTI, ParticleKind.STAR), 110, 1f, Modifier.fillMaxSize())
        Column(
            Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("✨ Happy New Year ✨", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                year.toString(),
                fontSize = 96.sp,
                fontWeight = FontWeight.Black,
                color = Gold,
                style = TextStyle(shadow = Shadow(color = Color(0xFFFF8F00), offset = Offset(0f, 0f), blurRadius = 28f))
            )
            Text(
                "On behalf of the ${SeasonalConfig.APP_NAME} team, Bq Sqwad Technologies and Bq Sqwad as a whole, we wish you a prosperous New Year $year.",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 420.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.SeasonalLetter(phase: SeasonPhase, now: Long) {
    val context = LocalContext.current
    val isChristmas = phase == SeasonPhase.CHRISTMAS
    val year = SeasonalCalendar.yearOf(now)
    val key = if (isChristmas) "letter_christmas_$year" else "letter_newyear_$year"
    val prefs = remember { context.getSharedPreferences(SeasonalNotifications.PREFS, Context.MODE_PRIVATE) }
    var show by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (!prefs.getBoolean(key, false)) {
            delay(2_500L) // let the app settle before the letter slides in
            prefs.edit()
                .putBoolean(key, true)
                .putBoolean(if (isChristmas) "notified_christmas_$year" else "notified_newyear_$year", true)
                .apply()
            show = true
        }
    }
    AnimatedVisibility(
        visible = show,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        val shape = RoundedCornerShape(22.dp)
        val colors = if (isChristmas) listOf(Color(0xFF7F0000), ChristmasRed, PineGreen) else listOf(Color(0xFF1A0B3D), Color(0xFF4527A0), Color(0xFF0D47A1))
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(16.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .background(Brush.linearGradient(colors), shape)
                .border(1.5.dp, Gold.copy(alpha = 0.8f), shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isChristmas) "\uD83C\uDF84" else "\uD83C\uDF86", fontSize = 28.sp)
                Spacer(Modifier.size(10.dp))
                Text(
                    if (isChristmas) "A Christmas letter for you" else "A New Year letter for you",
                    color = Gold,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (isChristmas) SeasonalNotifications.christmasLetter(year) else SeasonalNotifications.newYearLetter(year),
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontStyle = FontStyle.Italic
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .align(Alignment.End)
                    .background(Gold, RoundedCornerShape(50))
                    .clickable { show = false }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text("Thank you \u2764\uFE0F", color = Color(0xFF3E2723), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}
