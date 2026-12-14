package app.folio.goals

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.floor

private val Ring = Color(0xFFE2632D)

/** Home's goals card: today's ring, the week, the streak and the year's books. Tap to change targets. */
@Composable
fun ReadingGoalsCard(summary: GoalSummary, today: LocalDate, onEdit: () -> Unit) {
    val minutes = floor(summary.todayMinutes).toInt()
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Folio.colors.card)
            .clickable(onClickLabel = "Change reading goals", role = Role.Button, onClick = onEdit)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val progress by animateFloatAsState(summary.todayProgress, tween(700), label = "ring")
            Box(
                Modifier.size(84.dp).clearAndSetSemantics {
                    contentDescription = "Today's reading: $minutes of ${summary.dailyTarget} minutes"
                },
                contentAlignment = Alignment.Center,
            ) {
                val track = Folio.colors.separator
                Canvas(Modifier.size(84.dp)) {
                    val stroke = 9.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                    val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                    drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    if (progress > 0f) drawArc(Ring, -90f, 360f * progress, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$minutes", style = Folio.type.title2.copy(fontWeight = FontWeight.SemiBold), color = Folio.colors.label)
                    Text("of ${summary.dailyTarget} min", style = Folio.type.caption, color = Folio.colors.secondaryLabel)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text("Today’s Reading", style = Folio.type.headline, color = Folio.colors.label)
                Text(
                    when {
                        summary.todayMet -> "Goal met. Nice work."
                        minutes == 0 -> "Read ${summary.dailyTarget} minutes to keep your streak."
                        else -> "${summary.dailyTarget - minutes} more minutes to go."
                    },
                    style = Folio.type.subheadline,
                    color = Folio.colors.secondaryLabel,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when (summary.streak) {
                        0 -> "Start a streak today"
                        1 -> "1-day streak"
                        else -> "${summary.streak}-day streak"
                    },
                    style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = if (summary.streak > 0) Ring else Folio.colors.secondaryLabel,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            summary.week.forEach { day -> WeekDot(day, isToday = day.date == today, isFuture = day.date.isAfter(today)) }
        }

        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Folio.colors.separator))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Books Read This Year", style = Folio.type.headline, color = Folio.colors.label)
                Text(
                    if (summary.booksThisYear >= summary.yearlyTarget) {
                        "${summary.booksThisYear} of ${summary.yearlyTarget} \u00B7 goal reached"
                    } else {
                        "${summary.booksThisYear} of ${summary.yearlyTarget}"
                    },
                    style = Folio.type.subheadline,
                    color = Folio.colors.secondaryLabel,
                )
            }
            BookSlots(summary.booksThisYear, summary.yearlyTarget)
        }
    }
}

@Composable
private fun WeekDot(day: GoalDay, isToday: Boolean, isFuture: Boolean) {
    // From the configuration, so the day names change with the phone's language.
    val locale = LocalConfiguration.current.locales[0]
    val letter = day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
    val name = day.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "$name: " + when {
                day.met -> "goal met"
                isFuture -> "to come"
                else -> "${floor(day.minutes).toInt()} minutes"
            }
        },
    ) {
        Text(letter, style = Folio.type.caption, color = if (isToday) Folio.colors.label else Folio.colors.secondaryLabel)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (day.met) Ring else Color.Transparent)
                .border(1.5.dp, if (day.met) Ring else if (isToday) Folio.colors.label else Folio.colors.separator, CircleShape),
        )
    }
}

/** A row of book spines, filled for each book finished, up to twelve; larger goals show a bar. */
@Composable
private fun BookSlots(done: Int, target: Int) {
    if (target <= 12) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(target) { i ->
                Box(
                    Modifier.size(width = 9.dp, height = 26.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i < done) Ring else Folio.colors.separator),
                )
            }
        }
    } else {
        Box(Modifier.width(96.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Folio.colors.separator)) {
            Box(Modifier.fillMaxWidth((done.toFloat() / target).coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Ring))
        }
    }
}

/** Change the daily minutes and the yearly books. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalsSheet(settings: GoalSettings, summary: GoalSummary, onChange: (GoalSettings) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Reading Goals", style = Folio.type.title2.copy(fontFamily = SerifDisplay), color = Folio.colors.label)
            Spacer(Modifier.height(6.dp))
            Text(
                "Reading time counts while a book is open on screen. Goals stay on this phone.",
                style = Folio.type.subheadline,
                color = Folio.colors.secondaryLabel,
            )
            Spacer(Modifier.height(18.dp))
            val steps = GoalSettings.MINUTE_STEPS
            val i = steps.indexOfFirst { it >= settings.dailyMinutes }.takeIf { it >= 0 } ?: steps.lastIndex
            Stepper(
                label = "Daily Goal",
                value = "${settings.dailyMinutes} min",
                canDecrease = i > 0,
                canIncrease = i < steps.lastIndex,
                onDecrease = { onChange(settings.copy(dailyMinutes = steps[i - 1])) },
                onIncrease = { onChange(settings.copy(dailyMinutes = steps[(if (steps[i] == settings.dailyMinutes) i + 1 else i)])) },
            )
            Spacer(Modifier.height(10.dp))
            Stepper(
                label = "Books This Year",
                value = if (settings.yearlyBooks == 1) "1 book" else "${settings.yearlyBooks} books",
                canDecrease = settings.yearlyBooks > 1,
                canIncrease = settings.yearlyBooks < 365,
                onDecrease = { onChange(settings.copy(yearlyBooks = settings.yearlyBooks - 1)) },
                onIncrease = { onChange(settings.copy(yearlyBooks = settings.yearlyBooks + 1)) },
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "Longest streak: " + if (summary.longestStreak == 1) "1 day" else "${summary.longestStreak} days",
                style = Folio.type.footnote,
                color = Folio.colors.secondaryLabel,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, canDecrease: Boolean, canIncrease: Boolean, onDecrease: () -> Unit, onIncrease: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Folio.type.body, color = Folio.colors.label)
            Text(value, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
        }
        Row(Modifier.clip(RoundedCornerShape(9.dp)).background(Folio.colors.groupedBackground)) {
            StepButton("−", "Decrease $label", canDecrease, onDecrease)
            Box(Modifier.width(0.5.dp).height(32.dp).align(Alignment.CenterVertically).background(Folio.colors.separator))
            StepButton("+", "Increase $label", canIncrease, onIncrease)
        }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        symbol,
        style = Folio.type.title3,
        color = if (enabled) Folio.colors.label else Folio.colors.tertiaryLabel,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .width(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp)
            .semantics { contentDescription = description },
    )
}
