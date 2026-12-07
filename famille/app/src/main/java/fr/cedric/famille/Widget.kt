package fr.cedric.famille

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Widget d'écran d'accueil : une liste (choisie dans les réglages), à cocher sans ouvrir l'appli. */
class ListWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Store.init(context)
        provideContent { GlanceTheme { WidgetContent(context) } }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var job: Job? = null

        fun listId(ctx: Context): String =
            ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).getString("list", null)
                ?: Store.data.value.visibleLists.firstOrNull()?.id ?: ""

        fun setList(ctx: Context, id: String) {
            ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit().putString("list", id).apply()
            refresh(ctx)
        }

        fun refresh(ctx: Context) {
            job?.cancel()
            job = scope.launch {
                delay(500)
                runCatching { ListWidget().updateAll(ctx.applicationContext) }
            }
        }
    }
}

@Composable
private fun WidgetContent(ctx: Context) {
    val d = Store.data.value
    val list = d.list(ListWidget.listId(ctx))
    val bg = ColorProvider(Color(0xFF1C201D))
    val fg = ColorProvider(Color(0xFFE8ECE8))
    val muted = ColorProvider(Color(0xFFA3ABA4))
    val accent = ColorProvider(Color(0xFF5CC28D))
    Column(GlanceModifier.fillMaxSize().background(bg).cornerRadius(18.dp).padding(12.dp)) {
        if (list == null) {
            Text("Choisis la liste du widget dans Réglages", style = TextStyle(color = fg))
            return@Column
        }
        val open = d.itemsOf(list.id).filter { !it.checked }
            .sortedWith(compareBy({ list.rayons.indexOf(it.rayon).let { i -> if (i < 0) 999 else i } }, { it.createdAt }))
        Text(
            "${list.name} · ${open.size}",
            style = TextStyle(color = accent, fontWeight = FontWeight.Bold, fontSize = 16.sp),
            modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)
                .clickable(actionStartActivity(Intent(ctx, MainActivity::class.java).putExtra("tab", "lists:${list.id}"))),
        )
        if (open.isEmpty()) Text("Rien à acheter", style = TextStyle(color = muted))
        LazyColumn {
            items(open, itemId = { it.id.hashCode().toLong() }) { item ->
                Row(
                    GlanceModifier.fillMaxWidth().padding(vertical = 5.dp)
                        .clickable(actionRunCallback<ToggleAction>(actionParametersOf(ToggleAction.KEY to item.id))),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("○  ", style = TextStyle(color = accent, fontSize = 16.sp))
                    Text(
                        item.name + if (item.qty.isNotBlank()) " · ${item.qty}" else "",
                        style = TextStyle(color = fg, fontSize = 15.sp),
                    )
                }
            }
        }
    }
}

class ToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Store.init(context)
        parameters[KEY]?.let { Ops.toggle(it) }
        ListWidget().updateAll(context)
    }

    companion object {
        val KEY = ActionParameters.Key<String>("item")
    }
}

class ListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ListWidget()
}
