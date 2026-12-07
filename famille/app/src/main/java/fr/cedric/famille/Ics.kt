package fr.cedric.famille

import fr.cedric.famille.core.Event
import fr.cedric.famille.core.Recur
import fr.cedric.famille.core.toMs
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Lecture simple d'un calendrier .ics (emploi du temps, club, anniversaires…). */
object Ics {
    fun parse(text: String, assignee: String, color: Int): List<Event> {
        // lignes repliées : une ligne qui commence par un espace continue la précédente
        val lines = text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split("\n")
        val out = mutableListOf<Event>()
        var cur: MutableMap<String, String>? = null
        for (l in lines) {
            when {
                l.startsWith("BEGIN:VEVENT") -> cur = mutableMapOf()
                l.startsWith("END:VEVENT") -> { cur?.let { toEvent(it, assignee, color)?.let { e -> out += e } }; cur = null }
                cur != null && l.contains(":") -> {
                    val key = l.substringBefore(":")
                    val name = key.substringBefore(";")
                    cur[name] = l.substringAfter(":")
                    if (name == "DTSTART") cur["DTSTART_PARAMS"] = key
                }
            }
        }
        return out
    }

    private fun unescape(s: String) = s.replace("\\n", " ").replace("\\,", ",").replace("\\;", ";").trim()

    private fun toEvent(m: Map<String, String>, assignee: String, color: Int): Event? {
        val title = unescape(m["SUMMARY"] ?: return null)
        val raw = m["DTSTART"] ?: return null
        val params = m["DTSTART_PARAMS"] ?: ""
        val allDay = params.contains("VALUE=DATE") || raw.length == 8
        val start: LocalDateTime = try {
            when {
                allDay -> LocalDate.parse(raw.take(8), DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay()
                raw.endsWith("Z") -> ZonedDateTime.of(LocalDateTime.parse(raw.dropLast(1), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")), ZoneId.of("UTC"))
                    .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
                else -> {
                    val tz = Regex("TZID=([^;:]+)").find(params)?.groupValues?.get(1)
                    val ldt = LocalDateTime.parse(raw.take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
                    if (tz != null) runCatching { ldt.atZone(ZoneId.of(tz)).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() }.getOrDefault(ldt) else ldt
                }
            }
        } catch (e: Exception) { return null }
        val rrule = m["RRULE"] ?: ""
        val recur = when {
            rrule.contains("FREQ=WEEKLY") -> Recur.WEEK
            rrule.contains("FREQ=MONTHLY") -> Recur.MONTH
            rrule.contains("FREQ=YEARLY") -> Recur.YEAR
            else -> Recur.NONE
        }
        // sans répétition : on n'importe pas le passé lointain
        if (recur == Recur.NONE && start.isBefore(LocalDateTime.now().minusDays(7))) return null
        val uid = m["UID"] ?: (title + raw)
        return Event(
            id = "ics" + Integer.toHexString((uid + raw).hashCode()),
            title = title, start = start.toMs(), allDay = allDay, assignee = assignee,
            recur = recur, reminders = if (allDay) emptyList() else listOf(60), note = unescape(m["LOCATION"] ?: ""),
            color = color,
        )
    }
}
