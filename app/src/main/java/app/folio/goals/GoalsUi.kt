package app.folio.goals

import android.content.Context
import android.content.ClipData
import android.content.Intent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.folio.data.user.LibraryBook
import app.folio.ui.components.BookCover
import app.folio.ui.theme.Folio
import app.folio.ui.theme.SerifDisplay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Folio's own orange: one ring, never three, and never Activity's colours (see docs/reading-motivation.md). */
internal val Ring = Color(0xFFE2632D)

private fun days(n: Int) = if (n == 1) "1 day" else "$n days"
private fun minutesText(n: Int) = if (n == 1) "1 minute" else "$n minutes"
private val shortDate = DateTimeFormatter.ofPattern("MMM d")

/** Home's goals card: today's ring, the week, the streak and the year's books. Tap for rest days, pauses and targets. */
@Composable
fun ReadingGoalsCard(summary: GoalSummary, onEdit: () -> Unit) {
    val minutes = floor(summary.todayMinutes).toInt()
    val paused = summary.pausedUntil != null
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Folio.colors.card)
            .clickable(onClickLabel = "Reading goal options", role = Role.Button, onClick = onEdit)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val progress by animateFloatAsState(summary.todayProgress, tween(700), label = "ring")
            Box(
                Modifier.size(84.dp).alpha(if (paused) 0.45f else 1f).clearAndSetSemantics {
                    contentDescription = "Today's reading: $minutes of ${summary.dailyTarget} minutes"
                },
                contentAlignment = Alignment.Center,
            ) {
                GoalRing(progress, Modifier.size(84.dp), stroke = 9.dp)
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
                        paused -> "Goals paused until ${summary.pausedUntil!!.format(shortDate)}. Your streak waits."
                        summary.todayMet -> "Goal met. Nice work."
                        summary.restToday -> "Rest day. Your streak carries over."
                        minutes == 0 && summary.streak > 0 -> "Read ${minutesText(summary.dailyTarget)} to make it ${days(summary.streak + 1)}."
                        minutes == 0 -> "Read ${minutesText(summary.dailyTarget)} to start a streak."
                        else -> "${minutesText(summary.dailyTarget - minutes)} more to go."
                    },
                    style = Folio.type.subheadline,
                    color = Folio.colors.secondaryLabel,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when (summary.streak) {
                        0 -> "Start a streak today"
                        else -> "${summary.streak}-day streak"
                    },
                    style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = if (summary.streak > 0) Ring else Folio.colors.secondaryLabel,
                )
                // The record, as Apple Books keeps one: a broken streak still leaves something earned.
                val best = when {
                    summary.longestStreak > summary.streak -> "Best: ${days(summary.longestStreak)}"
                    summary.streak >= 3 -> "Your longest yet"
                    else -> null
                }
                if (best != null) Text(best, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            summary.week.forEach { day -> WeekDot(day, isToday = day.date == summary.today, isFuture = day.date.isAfter(summary.today)) }
        }

        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Folio.colors.separator))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Books Read This Year", style = Folio.type.headline, color = Folio.colors.label)
                Text(
                    if (summary.booksThisYear >= summary.yearlyTarget) {
                        "${summary.booksThisYear} of ${summary.yearlyTarget} · goal reached"
                    } else {
                        "${summary.booksThisYear} of ${summary.yearlyTarget}"
                    },
                    style = Folio.type.subheadline,
                    color = Folio.colors.secondaryLabel,
                )
            }
            BookSlots(summary.booksThisYear.toFloat(), summary.yearlyTarget)
        }
    }
}

@Composable
private fun GoalRing(progress: Float, modifier: Modifier, stroke: androidx.compose.ui.unit.Dp) {
    val track = Folio.colors.separator
    Canvas(modifier) {
        val px = stroke.toPx()
        val arcSize = androidx.compose.ui.geometry.Size(size.width - px, size.height - px)
        val topLeft = androidx.compose.ui.geometry.Offset(px / 2, px / 2)
        drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(px))
        if (progress > 0f) drawArc(Ring, -90f, 360f * progress, false, topLeft, arcSize, style = Stroke(px, cap = StrokeCap.Round))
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
                day.rest -> "rest day"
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
            contentAlignment = Alignment.Center,
        ) {
            // A rest day: a small dot, kept, not a failure.
            if (day.rest && !day.met) Box(Modifier.size(8.dp).clip(CircleShape).background(Folio.colors.secondaryLabel.copy(alpha = 0.5f)))
        }
    }
}

/** A row of book spines, filled for each book finished, up to twelve; larger goals show a bar. [done] may be fractional while a spine fills. */
@Composable
private fun BookSlots(done: Float, target: Int, height: androidx.compose.ui.unit.Dp = 26.dp) {
    if (target <= 12) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(target) { i ->
                val fill = (done - i).coerceIn(0f, 1f)
                Box(Modifier.size(width = height * 0.35f, height = height).clip(RoundedCornerShape(2.dp)).background(Folio.colors.separator)) {
                    if (fill > 0f) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height * fill).background(Ring),
                        )
                    }
                }
            }
        }
    } else {
        Box(Modifier.width(96.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Folio.colors.separator)) {
            Box(Modifier.fillMaxWidth((done / target).coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Ring))
        }
    }
}

/** Targets, rest days and pauses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalsSheet(
    settings: GoalSettings,
    summary: GoalSummary,
    onChange: (GoalSettings) -> Unit,
    onRest: () -> Unit,
    onUndoRest: () -> Unit,
    onPause: (days: Int) -> Unit,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Reading Goals", style = Folio.type.title2.copy(fontFamily = SerifDisplay), color = Folio.colors.label, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(6.dp))
            Text(
                "Reading time counts while a book is open on screen" +
                    (if (settings.countListening) " or an audiobook is playing" else "") + ". Goals stay on this phone.",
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

            // Rest days and pauses: a day off is part of a habit, not the end of one.
            SheetSection("Days Off")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Folio.colors.background)) {
                val paused = summary.pausedUntil
                when {
                    paused != null -> Unit
                    summary.restToday -> ActionRow("Today is a rest day", action = "Undo", onClick = onUndoRest)
                    summary.canRestToday -> ActionRow(
                        "Take a Rest Day",
                        detail = "Today won't count against your streak. ${summary.restDaysLeftThisWeek} left this week.",
                        action = "Rest",
                        onClick = onRest,
                    )
                    summary.todayMet -> ActionRow("Today's goal is met", detail = "No rest day needed.")
                    else -> ActionRow("Rest days used", detail = "You've taken this week's ${GoalBreaks.REST_DAYS_PER_WEEK} rest days.")
                }
                if (paused == null) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(Folio.colors.separator))
                if (paused != null) {
                    ActionRow("Paused until ${paused.format(shortDate)}", detail = "Your streak waits while goals are paused.", action = "Resume", onClick = onResume)
                } else {
                    var choosing by remember { mutableStateOf(false) }
                    ActionRow("Pause Goals", detail = "For a holiday, illness or a busy stretch.", action = if (choosing) "Cancel" else "Pause…", onClick = { choosing = !choosing })
                    if (choosing) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("1 Week" to 7, "2 Weeks" to 14, "1 Month" to 30, "3 Months" to 90).forEach { (label, length) ->
                                Text(
                                    label,
                                    style = Folio.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                                    color = Folio.colors.accent,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Folio.colors.groupedBackground)
                                        .clickable(role = Role.Button) { choosing = false; onPause(length) }
                                        .padding(vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "Current streak: ${days(summary.streak)} · Longest: ${days(summary.longestStreak)}",
                style = Folio.type.footnote,
                color = Folio.colors.secondaryLabel,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun SheetSection(text: String) {
    Text(
        text.uppercase(),
        style = Folio.type.footnote,
        color = Folio.colors.secondaryLabel,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun ActionRow(title: String, detail: String? = null, action: String? = null, onClick: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Folio.type.body, color = Folio.colors.label)
            if (detail != null) Text(detail, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
        }
        if (action != null) {
            Text(
                action,
                style = Folio.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = Folio.colors.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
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

/**
 * The one real celebration: a finished book. Shown once the reader closes, never over the last
 * page. The year's new spine fills in; no confetti.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedBookSheet(book: LibraryBook, summary: GoalSummary?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = Folio.colors.groupedBackground,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BookCover(book.coverPath, book.title, book.author, Modifier.width(120.dp).height(180.dp))
            Spacer(Modifier.height(20.dp))
            Text("YOU FINISHED", style = Folio.type.footnote.copy(fontWeight = FontWeight.SemiBold), color = Ring)
            Spacer(Modifier.height(4.dp))
            Text(
                book.title,
                style = Folio.type.title2.copy(fontFamily = SerifDisplay),
                color = Folio.colors.label,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (book.author.isNotBlank()) Text(book.author, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
            if (summary != null) {
                Spacer(Modifier.height(22.dp))
                val fill = remember { Animatable((summary.booksThisYear - 1).coerceAtLeast(0).toFloat()) }
                LaunchedEffect(summary.booksThisYear) { fill.animateTo(summary.booksThisYear.toFloat(), tween(900, delayMillis = 350)) }
                BookSlots(fill.value, summary.yearlyTarget, height = 34.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        summary.booksThisYear == summary.yearlyTarget -> "That's your goal for ${summary.today.year}: ${summary.yearlyTarget} ${if (summary.yearlyTarget == 1) "book" else "books"}."
                        summary.booksThisYear > summary.yearlyTarget -> "Book ${summary.booksThisYear} this year, past your goal of ${summary.yearlyTarget}."
                        else -> "Book ${summary.booksThisYear} of ${summary.yearlyTarget} this year."
                    },
                    style = Folio.type.body,
                    color = Folio.colors.label,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SheetButton("Share", filled = false, Modifier.weight(1f)) {
                    val line = "I just finished “${book.title}”" + (book.author.takeIf { it.isNotBlank() }?.let { " by $it" } ?: "") +
                        (summary?.let { ", book ${it.booksThisYear} of my ${it.yearlyTarget} this year" } ?: "") + "."
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line), null))
                }
                SheetButton("Done", filled = true, Modifier.weight(1f), onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun SheetButton(label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        label,
        style = Folio.type.headline,
        color = if (filled) Color.White else Folio.colors.accent,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (filled) Folio.colors.accent else Folio.colors.background)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
    )
}

/** Monday's look back at last week, next to the reader's usual week. Never a scolding. */
@Composable
fun WeekInReadingCard(week: WeekInReading, onDismiss: () -> Unit) {
    LookBackCard(title = "Your Week in Reading", subtitle = "${week.start.format(shortDate)} – ${week.start.plusDays(6).format(shortDate)}", onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth()) {
            Stat("${week.minutes.roundToInt()}", "minutes", Modifier.weight(1f))
            Stat("${week.daysRead}", if (week.daysRead == 1) "day read" else "days read", Modifier.weight(1f))
            Stat("${week.booksFinished}", if (week.booksFinished == 1) "book finished" else "books finished", Modifier.weight(1f))
        }
        week.usualMinutes?.let { usual ->
            val diff = (week.minutes - usual).roundToInt()
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    abs(diff) < 5 -> "About your usual week."
                    diff > 0 -> "${minutesText(diff)} more than your usual week."
                    else -> "A quieter week than usual. Every page counts."
                },
                style = Folio.type.subheadline,
                color = Folio.colors.secondaryLabel,
            )
        }
    }
}

/** December's look back at the year, with a picture to share. */
@Composable
fun YearInReadingCard(year: YearInReading, books: List<LibraryBook>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    LookBackCard(title = "Your Year in Reading", subtitle = "${year.year}", onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth()) {
            Stat(hoursText(year.minutes), if (year.minutes < 60) "minutes" else "hours", Modifier.weight(1f))
            Stat("${year.books.size}", if (year.books.size == 1) "book" else "books", Modifier.weight(1f))
            Stat("${year.daysRead}", if (year.daysRead == 1) "day" else "days", Modifier.weight(1f))
            Stat("${year.longestStreak}", "best streak", Modifier.weight(1f))
        }
        if (books.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            // The year's covers, slightly overlapped like books on a table.
            Box(Modifier.fillMaxWidth().height(84.dp)) {
                books.take(8).forEachIndexed { i, b ->
                    BookCover(
                        b.coverPath,
                        b.title,
                        b.author,
                        Modifier.offset(x = (i * 38).dp).width(56.dp).height(84.dp),
                        elevation = 2.dp,
                    )
                }
            }
        }
        year.topMonth?.let { month ->
            Spacer(Modifier.height(12.dp))
            Text(
                "You read the most in ${month.getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0])}.",
                style = Folio.type.subheadline,
                color = Folio.colors.secondaryLabel,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Share Your Year",
            style = Folio.type.headline,
            color = Folio.colors.accent,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { shareYear(context, year, books) }.padding(vertical = 6.dp),
        )
    }
}

internal fun hoursText(minutes: Double): String = when {
    minutes < 60 -> "${minutes.roundToInt()}"
    minutes < 600 -> "%.1f".format(minutes / 60).removeSuffix(".0")
    else -> "${(minutes / 60).roundToInt()}"
}

@Composable
private fun LookBackCard(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Folio.colors.card)
            .padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(title, style = Folio.type.headline, color = Folio.colors.label, modifier = Modifier.semantics { heading() })
                Text(subtitle, style = Folio.type.subheadline, color = Folio.colors.secondaryLabel)
            }
            Icon(
                Icons.Filled.Close,
                contentDescription = "Hide $title",
                tint = Folio.colors.tertiaryLabel,
                modifier = Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss).padding(12.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.padding(end = 10.dp)) { content() }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = Folio.type.title2.copy(fontFamily = SerifDisplay, fontWeight = FontWeight.SemiBold), color = Folio.colors.label)
        Text(label, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
    }
}

private fun shareYear(context: Context, year: YearInReading, books: List<LibraryBook>) {
    val uri = YearCard.render(context, year, books) ?: return
    val intent = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        // The share sheet previews the picture only when it's also given as ClipData.
        .apply { clipData = ClipData.newRawUri(null, uri) }
        .putExtra(Intent.EXTRA_TEXT, "My ${year.year} in reading: ${year.books.size} ${if (year.books.size == 1) "book" else "books"}.")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}

/** Today's look-back for Home, if one is due and not hidden. */
fun dueLookBack(today: LocalDate, seen: Set<String>): List<LookBack> = LookBack.forToday(today).filter { it.id !in seen }
