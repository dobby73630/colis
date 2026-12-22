package fr.cedric.famille

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Event
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.REMINDER_CHOICES
import fr.cedric.famille.core.Recur
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.occurrences
import fr.cedric.famille.core.recurLabel
import fr.cedric.famille.core.reminderLabel
import fr.cedric.famille.core.toLocal
import fr.cedric.famille.core.toMs
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val FR = Locale.FRENCH

@Composable
fun AgendaScreen(modifier: Modifier, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    var agendaMenu by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf<String?>(null) }
    var importUrl by remember { mutableStateOf(false) }
    val icsPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importText = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.toString(Charsets.UTF_8) }.getOrNull()
    }
    val d by Store.data.collectAsState()
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    var filter by remember { mutableStateOf("all") }
    var editing by remember { mutableStateOf<Event?>(null) }
    val today = LocalDate.now()

    // grille : du lundi de la 1re semaine au dimanche de la dernière
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val gridEnd = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).plusDays(1)
    val weeks = (java.time.temporal.ChronoUnit.DAYS.between(gridStart, gridEnd) / 7).toInt()
    val monthOcc = occurrences(d.events, gridStart.atStartOfDay(), gridEnd.atStartOfDay())
        .filter { filter == "all" || it.event.concerns(filter) }
    val occ = if (selected != null) monthOcc.filter { it.start.toLocalDate() == selected }
        else monthOcc.filter { YearMonth.from(it.start) == month && (month != YearMonth.from(today) || !it.start.toLocalDate().isBefore(today)) }

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        month.format(DateTimeFormatter.ofPattern("MMMM yyyy", FR)).replaceFirstChar { it.uppercase() },
                        fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).clickable { month = YearMonth.now(); selected = null },
                    )
                    IconButton(onClick = { month = month.minusMonths(1); selected = null }) { Icon(Icons.Default.KeyboardArrowLeft, "Mois précédent") }
                    IconButton(onClick = { month = month.plusMonths(1); selected = null }) { Icon(Icons.Default.KeyboardArrowRight, "Mois suivant") }
                    Box {
                        IconButton(onClick = { agendaMenu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                        androidx.compose.material3.DropdownMenu(expanded = agendaMenu, onDismissRequest = { agendaMenu = false }) {
                            androidx.compose.material3.DropdownMenuItem(text = { Text("Importer un fichier .ics") },
                                onClick = { agendaMenu = false; icsPicker.launch(arrayOf("text/calendar", "text/*", "application/octet-stream")) })
                            androidx.compose.material3.DropdownMenuItem(text = { Text("Importer depuis une adresse web") },
                                onClick = { agendaMenu = false; importUrl = true })
                            androidx.compose.material3.DropdownMenuItem(text = { Text("Réglages") }, onClick = { agendaMenu = false; onSettings() })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(filter == "all", { filter = "all" }, label = { Text("Tous") })
                    d.members.forEach { m -> FilterChip(filter == m.id, { filter = m.id }, label = { Text(m.name) }) }
                }
            }
            item {
                val weekField = WeekFields.ISO.weekOfWeekBasedYear()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(6.dp),
                ) {
                    Row {
                        Text("S", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp))
                        listOf("L", "M", "M", "J", "V", "S", "D").forEach {
                            Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        }
                    }
                    for (w in 0 until weeks) {
                        val monday = gridStart.plusWeeks(w.toLong())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${monday.get(weekField)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
                            for (i in 0 until 7) {
                                val day = monday.plusDays(i.toLong())
                                val inMonth = YearMonth.from(day) == month
                                val isSel = selected == day
                                val isToday = day == today
                                val holiday = fr.cedric.famille.core.joursFeries(day.year)[day]
                                val dots = monthOcc.filter { it.start.toLocalDate() == day }.map { it.event }.distinctBy { if (it.color >= 0) "c${it.color}" else it.assignee }.take(3)
                                val fg = when {
                                    isSel -> MaterialTheme.colorScheme.onPrimary
                                    isToday -> MaterialTheme.colorScheme.primary
                                    holiday != null && inMonth -> MaterialTheme.colorScheme.error
                                    inMonth -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.outline
                                }
                                Column(
                                    Modifier.weight(1f).height(48.dp).padding(2.dp).clip(RoundedCornerShape(10.dp))
                                        .background(when {
                                            isSel -> MaterialTheme.colorScheme.primary
                                            holiday != null && inMonth -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                                            isToday -> MaterialTheme.colorScheme.primaryContainer
                                            else -> androidx.compose.ui.graphics.Color.Transparent
                                        })
                                        .clickable {
                                            selected = if (isSel) null else day
                                            if (!inMonth) month = YearMonth.from(day)
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text("${day.dayOfMonth}", fontSize = 15.sp, color = fg,
                                        fontWeight = if (isToday) FontWeight.Black else if (inMonth) FontWeight.SemiBold else FontWeight.Normal)
                                    Row(Modifier.height(7.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                        dots.forEach { Box(Modifier.size(5.dp).clip(CircleShape).background(if (isSel) fg else eventColor(it))) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    if (selected != null) selected!!.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR)).replaceFirstChar { it.uppercase() }
                    else if (month == YearMonth.from(today)) "À venir ce mois-ci" else "Rendez-vous du mois",
                    fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 4.dp),
                )
            }
            val feries = fr.cedric.famille.core.joursFeries(month.year).filter { (k, _) ->
                if (selected != null) k == selected else YearMonth.from(k) == month }
            items(feries.entries.toList(), key = { "ferie" + it.key }) { (k, v) ->
                val past = k.isBefore(today)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = if (past) 0.25f else 0.55f))
                        .clickable { selected = k }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("🇫🇷", fontSize = 18.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text("Jour férié", fontSize = 12.sp, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f))
                    }
                    Text(k.format(DateTimeFormatter.ofPattern("EEE d MMM", FR)), fontSize = 13.sp, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (occ.isEmpty() && feries.isEmpty()) item {
                Text(if (selected != null) "Rien ce jour-là." else "Aucun rendez-vous.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
            }
            items(occ, key = { it.event.id + it.startMs }) { o ->
                val e = o.event
                Card(
                    Modifier.fillMaxWidth().clickable { editing = e }, shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(Modifier.padding(14.dp)) {
                        Box(Modifier.width(5.dp).height(56.dp).clip(RoundedCornerShape(2.dp)).background(eventColor(e)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(e.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                Text(
                                    o.start.format(DateTimeFormatter.ofPattern("EEE d", FR)) + if (e.allDay) "" else " · " + o.start.format(DateTimeFormatter.ofPattern("HH:mm")),
                                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                if (e.assignee == "both") "Pour les deux" else "Attribué à " + d.memberName(e.assignee),
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = memberColor(e.assignee),
                            )
                            val extra = listOfNotNull(
                                if (e.recur != Recur.NONE) recurLabel(e.recur) else null,
                                e.reminders.sorted().joinToString(", ") { reminderLabel(it).lowercase() }.takeIf { it.isNotBlank() }?.let { "rappel $it" },
                            ).joinToString(" · ")
                            if (extra.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (e.recur != Recur.NONE) Icons.Default.Refresh else Icons.Default.Notifications, null,
                                    modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                Text(extra, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (e.note.isNotBlank()) Text(e.note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = {
                val day = selected ?: today
                editing = Event(
                    title = "", start = day.atTime(if (day == today) LocalTime.now().plusHours(1).withMinute(0) else LocalTime.of(9, 0)).toMs(),
                    assignee = Store.me.ifBlank { "both" }, createdBy = Store.me,
                )
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Default.Add, "Nouveau rendez-vous") }
    }

    editing?.let { e -> EventSheet(e, d, isNew = d.events.none { it.id == e.id }, onDismiss = { editing = null }) }
    if (importUrl) {
        var url by remember { mutableStateOf("") }
        val sc = androidx.compose.runtime.rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { importUrl = false },
            title = { Text("Adresse du calendrier") },
            text = { OutlinedTextField(url, { url = it }, placeholder = { Text("https://… .ics") }, singleLine = true) },
            confirmButton = {
                Button(enabled = url.isNotBlank(), onClick = {
                    sc.launch {
                        val t = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { fr.cedric.famille.core.http(url.trim().replace("webcal://", "https://"), method = "GET").text }.getOrNull()
                        }
                        importUrl = false
                        if (t == null || !t.contains("BEGIN:VCALENDAR")) android.widget.Toast.makeText(ctx, "Calendrier illisible à cette adresse", android.widget.Toast.LENGTH_LONG).show()
                        else importText = t
                    }
                }) { Text("Importer") }
            },
            dismissButton = { TextButton(onClick = { importUrl = false }) { Text("Annuler") } },
        )
    }
    importText?.let { txt -> ImportDialog(txt, d, onDismiss = { importText = null }) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EventSheet(e: Event, d: AppData, isNew: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(e.title) }
    var start by remember { mutableStateOf(e.start.toLocal()) }
    var allDay by remember { mutableStateOf(e.allDay) }
    var who by remember { mutableStateOf(e.assignee) }
    var recur by remember { mutableStateOf(e.recur) }
    var reminders by remember { mutableStateOf(e.reminders.toSet()) }
    var note by remember { mutableStateOf(e.note) }
    var color by remember { mutableStateOf(e.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (isNew) "Nouveau rendez-vous" else "Rendez-vous", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(title, { title = it }, label = { Text("Titre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    DatePickerDialog(ctx, { _, y, m, dd -> start = start.withYear(y).withMonth(m + 1).withDayOfMonth(dd) },
                        start.year, start.monthValue - 1, start.dayOfMonth).show()
                }, modifier = Modifier.weight(1f)) { Text(start.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", FR))) }
                if (!allDay) OutlinedButton(onClick = {
                    TimePickerDialog(ctx, { _, h, mi -> start = start.withHour(h).withMinute(mi) }, start.hour, start.minute, true).show()
                }) { Text(start.format(DateTimeFormatter.ofPattern("HH:mm"))) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Toute la journée", modifier = Modifier.weight(1f))
                Switch(allDay, { allDay = it })
            }
            Label("Pour")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.members.forEach { m -> FilterChip(who == m.id, { who = m.id }, label = { Text(m.name) }) }
                FilterChip(who == "both", { who = "both" }, label = { Text("Les deux") })
            }
            Label("Répéter")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Recur.NONE, Recur.WEEK, Recur.MONTH, Recur.YEAR).forEach { r ->
                    FilterChip(recur == r, { recur = r }, label = { Text(recurLabel(r)) })
                }
            }
            Label(if (allDay) "Rappels (base : 9 h le jour même)" else "Rappels")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                REMINDER_CHOICES.forEach { m ->
                    FilterChip(m in reminders, { reminders = if (m in reminders) reminders - m else reminders + m }, label = { Text(reminderLabel(m)) })
                }
            }
            Label("Couleur")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(memberColor(who)).clickable { color = -1 },
                    contentAlignment = Alignment.Center,
                ) { Text(if (color < 0) "✓" else "A", color = MaterialTheme.colorScheme.background, fontWeight = FontWeight.Bold) }
                EVENT_COLORS.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(if (isDark()) c.second else c.first).clickable { color = i },
                        contentAlignment = Alignment.Center,
                    ) { if (color == i) Text("✓", color = MaterialTheme.colorScheme.background, fontWeight = FontWeight.Bold) }
                }
            }
            Text(
                if (color < 0) "A = couleur de la personne (automatique)" else EVENT_COLORS[color].third,
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            if (!isNew && e.modifiedBy.isNotBlank()) Text(
                "Modifié par " + d.memberName(e.modifiedBy), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!isNew) OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Supprimer", color = MaterialTheme.colorScheme.error)
                }
                Button(enabled = title.isNotBlank(), onClick = {
                    val s = if (allDay) start.toLocalDate().atStartOfDay() else start
                    Ops.saveEvent(e.copy(title = title.trim(), start = s.toMs(), allDay = allDay, assignee = who,
                        recur = recur, reminders = reminders.sorted(), note = note.trim(), color = color))
                    onDismiss()
                }, modifier = Modifier.weight(2f).height(48.dp)) { Text("Enregistrer") }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${short(e.title)} » ?") },
        text = { if (e.recur != Recur.NONE) Text("Toutes les occurrences seront supprimées.") },
        confirmButton = { TextButton(onClick = { Ops.deleteEvent(e.id); confirmDelete = false; onDismiss() }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

/** Choix de la personne et de la couleur avant d'importer un calendrier. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportDialog(text: String, d: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var who by remember { mutableStateOf("both") }
    var color by remember { mutableStateOf(-1) }
    val preview = remember(text) { Ics.parse(text, "both", -1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importer ${preview.size} rendez-vous") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preview.take(5).joinToString("\n") { it.title }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Label("Pour")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.members.forEach { m -> FilterChip(who == m.id, { who = m.id }, label = { Text(m.name) }) }
                    FilterChip(who == "both", { who = "both" }, label = { Text("Les deux") })
                }
                Label("Couleur")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(color < 0, { color = -1 }, label = { Text("Auto") })
                    EVENT_COLORS.forEachIndexed { i, c -> FilterChip(color == i, { color = i }, label = { Text(c.third) }) }
                }
                Text("Les rendez-vous déjà importés ne sont pas dupliqués.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = preview.isNotEmpty(), onClick = {
                Ops.importEvents(Ics.parse(text, who, color))
                android.widget.Toast.makeText(ctx, "Calendrier importé", android.widget.Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text("Importer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun Label(t: String) = Text(t, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
