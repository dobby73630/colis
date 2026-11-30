package fr.cedric.famille.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

data class Occurrence(val event: Event, val start: LocalDateTime) {
    val startMs get() = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

fun Long.toLocal(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())
fun LocalDateTime.toMs(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Toutes les occurrences des rendez-vous qui commencent entre `from` (inclus) et `to` (exclu). */
fun occurrences(events: List<Event>, from: LocalDateTime, to: LocalDateTime): List<Occurrence> {
    val out = mutableListOf<Occurrence>()
    for (e in events) {
        if (e.deleted) continue
        val first = e.start.toLocal()
        if (e.recur == Recur.NONE) {
            if (!first.isBefore(from) && first.isBefore(to)) out += Occurrence(e, first)
            continue
        }
        var n = 0L
        while (n < 2000) {
            val s = when (e.recur) {
                Recur.WEEK -> first.plusWeeks(n)
                Recur.MONTH -> first.plusMonths(n)
                else -> first.plusYears(n)
            }
            if (!s.isBefore(to)) break
            if (!s.isBefore(from)) out += Occurrence(e, s)
            n++
        }
    }
    return out.sortedBy { it.start }
}

fun reminderLabel(min: Int): String = when {
    min == 0 -> "À l'heure"
    min < 60 -> "$min min avant"
    min < 1440 -> "${min / 60} h avant"
    min == 1440 -> "La veille"
    else -> "${min / 1440} jours avant"
}

val REMINDER_CHOICES = listOf(0, 10, 30, 60, 120, 1440, 2880)

fun recurLabel(r: String) = when (r) {
    Recur.WEEK -> "Chaque semaine"
    Recur.MONTH -> "Chaque mois"
    Recur.YEAR -> "Chaque année"
    else -> "Jamais"
}
