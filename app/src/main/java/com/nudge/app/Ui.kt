package com.nudge.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF17324D)
val Paper = Color(0xFFEAF0F6)
val Sun = Color(0xFFFFD66B)
val Mint = Color(0xFF8FD3C1)
val Lilac = Color(0xFFB9B4F0)
val Coral = Color(0xFFFFB4A2)
val Danger = Color(0xFF9B1C3A)

val Tints = listOf(Color(0xFFF5B5D4), Color(0xFFD5E88F), Color(0xFFFFCB9A), Color(0xFFA9D4F5), Mint, Lilac)
fun Reminder.color() = if (custom.isBlank()) kind.color() else Tints[tint.mod(Tints.size)]
fun Kind.color() = when (this) { Kind.TASK -> Color(0xFFA9D4F5); Kind.MEDICINE -> Sun; Kind.SUPPLEMENT -> Coral; Kind.WORKOUT -> Lilac; Kind.HABIT -> Mint }

@OptIn(ExperimentalTextApi::class)
private val Bricolage = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Bold, FontWeight.ExtraBold).map {
        Font(R.font.bricolage, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

@Composable
fun NudgeTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.own() = copy(fontFamily = Bricolage)
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink, onPrimary = Color.White, background = Paper, onBackground = Ink,
            surface = Color.White, onSurface = Ink, onSurfaceVariant = Ink, outline = Ink,
            surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Paper,
            secondaryContainer = Mint, onSecondaryContainer = Ink, primaryContainer = Sun, onPrimaryContainer = Ink,
            tertiaryContainer = Lilac, onTertiaryContainer = Ink,
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.own(), bodyMedium = base.bodyMedium.own(), bodySmall = base.bodySmall.own(),
            titleLarge = base.titleLarge.own(), titleMedium = base.titleMedium.own(), headlineSmall = base.headlineSmall.own(),
            labelLarge = base.labelLarge.own(), labelMedium = base.labelMedium.own(), labelSmall = base.labelSmall.own(),
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = Paper, contentColor = Ink, content = content)
    }
}

@Composable
fun T(text: String, size: Int = 16, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier, color: Color = Color.Unspecified) =
    Text(text, modifier, color = color, fontFamily = Bricolage, fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = weight)

/** Shrinks a little while held. */
@Composable
fun Modifier.press(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) 0.97f else 1f, spring(dampingRatio = 1f, stiffness = 1750f), label = "press")
    return scale(s)
}

/** The pill: solid with a ledge while open, dashed once it is dealt with. */
@Composable
fun Pill(title: String, sub: String = "", end: String = "", open: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(40.dp)
    Box(Modifier.fillMaxWidth().press(source).padding(bottom = 4.dp)) {
        if (open) Box(Modifier.matchParentSize().offset(y = 4.dp).background(Ink, shape))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .then(
                    if (open) Modifier.background(Color.White, shape).then(Modifier.outline())
                    else Modifier.outline(dashed = true),
                )
                .clip(shape).clickable(source, ripple(), role = Role.Button, onClick = onClick)
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                T(title, 18, FontWeight.Bold)
                if (sub.isNotBlank()) T(sub, 13)
            }
            if (end.isNotBlank()) T(end, 14, FontWeight.Bold, Modifier.padding(start = 12.dp))
        }
    }
}

fun Modifier.outline(dashed: Boolean = false, radius: Int = 40) = drawBehind {
    val w = 2.dp.toPx()
    val r = minOf(radius.dp.toPx(), size.height / 2)
    drawRoundRect(
        Ink, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), CornerRadius(r),
        style = Stroke(w, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null),
    )
}

@Composable
fun Compartment(label: String, color: Color, note: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(color, RoundedCornerShape(28.dp)).animateContentSize().padding(14.dp, 12.dp, 14.dp, 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            T(label, 15, FontWeight.ExtraBold)
            T(note, 14)
        }
        content()
    }
}

@Composable
fun Big(text: String, modifier: Modifier = Modifier, solid: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick, modifier.heightIn(min = 56.dp).press(source), enabled = enabled, interactionSource = source,
        border = BorderStroke(2.dp, if (enabled) Ink else Ink.copy(alpha = 0.3f)),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (solid) Ink else Color.White, contentColor = if (solid) Color.White else Ink,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) { T(text, 17, FontWeight.Bold) }
}

@Composable
fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        selected = on, onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp),
        color = animateColorAsState(if (on) Ink else Color.White, label = "choice").value,
        contentColor = animateColorAsState(if (on) Color.White else Ink, label = "choiceText").value, border = BorderStroke(2.dp, Ink),
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), Alignment.Center) { T(text, 15, FontWeight.Bold) }
    }
}
