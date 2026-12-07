package fr.cedric.famille

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.cedric.famille.core.AppData
import fr.cedric.famille.core.Event
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.nowMs
import fr.cedric.famille.core.occurrences
import fr.cedric.famille.core.reminderLabel
import fr.cedric.famille.core.toLocal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

class FamilleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifs.createChannels(this)
        Store.deviceKind = "phone"
        Store.appVersion = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }.getOrDefault("")
        Store.init(this)
        Distances.init(this)
        Store.changeListeners += { Reminders.reschedule(this, it) }
        Store.changeListeners += { ListWidget.refresh(this) }
        Store.changeListeners += { runCatching { BudgetAlert.check(this, it) } }
        Store.changeListeners += { WearLink.pushData(this) }
        WearLink.pushAll(this)
        Store.remoteListeners += { before, after ->
            Notifs.notifyAssigned(this, before, after)
            Notifs.notifyItems(this, before, after)
            Notifs.notifyShopping(this, before, after)
        }
        if (Store.lastNotified == 0L) Store.lastNotified = nowMs()
        if (Store.lastItemsNotified == 0L) Store.lastItemsNotified = nowMs()
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, req)
        Reminders.reschedule(this, Store.data.value)
    }
}

/** Synchro en arrière-plan (appli fermée), toutes les 15 min environ. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        Store.sync()
        Reminders.reschedule(applicationContext, Store.data.value)
        return Result.success()
    }
}

// ------------------------------------------------------------ notifications

object Notifs {
    const val CH_REMINDER = "rappels"
    const val CH_ASSIGNED = "attribues"
    const val CH_LISTS = "listes"
    const val CH_SHOP = "courses"
    private const val SESSION_GAP = 2 * 3600_000L
    private val fmt = DateTimeFormatter.ofPattern("EEE d MMM 'à' HH:mm", Locale.FRENCH)
    private val fmtDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDER, "Rappels de rendez-vous", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ASSIGNED, "Rendez-vous attribués", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_LISTS, "Listes : ajouts de l'autre personne", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SHOP, "Courses en cours de l'autre personne", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context, tab: String, code: Int) = PendingIntent.getActivity(
        ctx, code, Intent(ctx, MainActivity::class.java).putExtra("tab", tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Prévient quand l'autre personne ajoute (ou remet) des articles ou crée une liste. */
    fun notifyItems(ctx: Context, before: AppData, after: AppData) {
        val me = Store.me
        if (me.isBlank()) return
        val since = Store.lastItemsNotified
        var maxT = since
        val byList = LinkedHashMap<String, MutableList<fr.cedric.famille.core.Item>>()
        for (a in after.items) {
            if (a.updatedAt <= since || a.modBy.isBlank() || a.modBy == me || a.modBy == "auto") continue
            if (!a.isActive() || a.checked) continue
            val b = before.items.firstOrNull { it.id == a.id }
            if (b != null && b.isActive() && !b.checked && b.listId == a.listId) continue // déjà sur la liste
            byList.getOrPut(a.listId) { mutableListOf() } += a
            if (a.updatedAt > maxT) maxT = a.updatedAt
        }
        for ((listId, its) in byList) {
            val list = after.list(listId) ?: continue
            val who = after.memberName(its.first().modBy)
            val n = its.size
            show(ctx, ("list" + listId).hashCode(), CH_LISTS,
                "$who a ajouté $n article${if (n > 1) "s" else ""} · ${list.name}",
                its.joinToString(", ") { it.name }, tab = "lists:$listId")
        }
        for (l in after.lists) {
            if (l.deleted || l.updatedAt <= since || before.lists.any { it.id == l.id }) continue
            show(ctx, ("newlist" + l.id).hashCode(), CH_LISTS, "Nouvelle liste : ${l.name}", "Créée sur l'autre téléphone", tab = "lists:${l.id}")
            if (l.updatedAt > maxT) maxT = l.updatedAt
        }
        if (maxT > since) Store.lastItemsNotified = maxT
    }

    /**
     * L'autre personne coche des articles : une notification au début des
     * courses, puis la même notification se met à jour sans resonner.
     */
    fun notifyShopping(ctx: Context, before: AppData, after: AppData) {
        val me = Store.me
        if (me.isBlank()) return
        val prefs = ctx.getSharedPreferences("courses", Context.MODE_PRIVATE)
        val since = prefs.getLong("since", 0L).let { if (it == 0L) nowMs().also { t -> prefs.edit().putLong("since", t).apply() } else it }
        val ticks = after.items.filter { a ->
            a.checked && a.checkU > since && a.modBy.isNotBlank() && a.modBy != me && a.modBy != "auto" &&
                before.items.firstOrNull { it.id == a.id }?.let { b -> !b.checked || b.checkU != a.checkU } != false
        }
        if (ticks.isEmpty()) return
        var maxT = since
        for ((listId, its) in ticks.groupBy { it.listId }) {
            val list = after.list(listId) ?: continue
            val last = prefs.getLong("last_$listId", 0L)
            val newest = its.maxOf { it.checkU }
            val sessionStart = if (newest - last > SESSION_GAP) newest else prefs.getLong("start_$listId", newest)
            val who = after.memberName(its.first().modBy)
            val done = after.itemsOf(listId).filter { it.checked && it.checkU >= sessionStart }
            val left = after.itemsOf(listId).count { !it.checked }
            show(
                ctx, ("shop$listId$sessionStart").hashCode(), CH_SHOP,
                "$who fait les courses · ${list.name}",
                "${done.size} coché${if (done.size > 1) "s" else ""}, $left restant${if (left > 1) "s" else ""} : " +
                    done.sortedByDescending { it.checkU }.take(6).joinToString(", ") { it.name },
                tab = "lists:$listId", silentUpdate = true,
            )
            prefs.edit().putLong("last_$listId", newest).putLong("start_$listId", sessionStart).apply()
            if (newest > maxT) maxT = newest
        }
        prefs.edit().putLong("since", maxT).apply()
    }

    fun show(ctx: Context, id: Int, channel: String, title: String, text: String, tab: String = "agenda", silentUpdate: Boolean = false) {
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(silentUpdate)
            .setContentIntent(openApp(ctx, tab, id))
            .setPriority(if (channel == CH_REMINDER) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {}
    }

    fun whenText(e: Event): String = if (e.allDay) e.start.toLocal().format(fmtDay) else e.start.toLocal().format(fmt)

    /** Prévient quand l'autre personne attribue ou modifie un rendez-vous qui me concerne. */
    fun notifyAssigned(ctx: Context, before: AppData, after: AppData) {
        val me = Store.me
        if (me.isBlank()) return
        val since = Store.lastNotified
        var maxT = since
        for (e in after.events) {
            if (e.updatedAt <= since || e.modifiedBy == me || e.modifiedBy.isBlank()) continue
            val old = before.events.firstOrNull { it.id == e.id }
            if (old == e) continue
            val wasMine = old?.concerns(me) == true
            if (!e.concerns(me) && !wasMine) continue
            val who = after.memberName(e.modifiedBy)
            val (title, text) = when {
                e.deleted -> "Rendez-vous supprimé" to "${e.title} — par $who"
                old == null || !wasMine -> "Nouveau rendez-vous pour toi" to "${e.title}, ${whenText(e)} — par $who"
                !e.concerns(me) -> "Rendez-vous réattribué" to "${e.title} n'est plus pour toi — par $who"
                else -> "Rendez-vous modifié" to "${e.title}, ${whenText(e)} — par $who"
            }
            show(ctx, e.id.hashCode(), CH_ASSIGNED, title, text)
            if (e.updatedAt > maxT) maxT = e.updatedAt
        }
        if (maxT > since) Store.lastNotified = maxT
    }
}

// ------------------------------------------------------------ rappels

object Reminders {
    private const val DAYS_AHEAD = 35L

    fun reschedule(ctx: Context, d: AppData) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val prefs = ctx.getSharedPreferences("rappels", Context.MODE_PRIVATE)
        // annuler les anciens
        prefs.getStringSet("codes", emptySet())!!.forEach { c ->
            am.cancel(pending(ctx, c.toInt(), "", ""))
        }
        val me = Store.me
        val codes = mutableSetOf<String>()
        val now = LocalDateTime.now()
        val nowMs = nowMs()
        val occ = occurrences(d.events, now.minusDays(3), now.plusDays(DAYS_AHEAD))
        for (o in occ) {
            if (me.isNotBlank() && !o.event.concerns(me)) continue
            val base = if (o.event.allDay) o.start.withHour(9).withMinute(0) else o.start
            for (min in o.event.reminders) {
                val atMs = base.minusMinutes(min.toLong()).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (atMs <= nowMs) continue
                val code = (o.event.id + o.startMs + "/" + min).hashCode()
                val title = o.event.title
                val text = Notifs.whenText(o.event.copy(start = o.startMs)) + " (rappel : " + reminderLabel(min).lowercase() + ")"
                val pi = pending(ctx, code, title, text)
                try {
                    if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                    } else {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                    }
                    codes += code.toString()
                } catch (_: SecurityException) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                    codes += code.toString()
                }
            }
        }
        prefs.edit().putStringSet("codes", codes).apply()
    }

    private fun pending(ctx: Context, code: Int, title: String, text: String) = PendingIntent.getBroadcast(
        ctx, code,
        Intent(ctx, ReminderReceiver::class.java).putExtra("title", title).putExtra("text", text).putExtra("code", code),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: return
        Notifs.show(ctx, intent.getIntExtra("code", 0), Notifs.CH_REMINDER, title, intent.getStringExtra("text") ?: "")
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        Reminders.reschedule(ctx, Store.data.value)
    }
}
