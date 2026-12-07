package fr.cedric.famille.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class SyncState { OFF, IDLE, SYNCING, ERROR }

/** Dernière action annulable : articles dans leur état d'avant. */
data class Undo(val label: String, val items: List<Item>, val at: Long)

/**
 * Données de l'appli : copie locale (fonctionne hors connexion) + synchro
 * avec un fichier unique dans Dropbox. Partagé par le téléphone et la montre.
 */
object Store {
    private const val DATA_FILE = "/famille.json"
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    private var initialized = false

    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data
    val syncState = MutableStateFlow(SyncState.OFF)
    val syncMessage = MutableStateFlow("")
    val lastSync = MutableStateFlow(0L)
    val undo = MutableStateFlow<Undo?>(null)

    /** Appelé après chaque changement venu de l'autre appareil : (avant, après). */
    val remoteListeners = mutableListOf<(AppData, AppData) -> Unit>()
    /** Appelé après chaque modification des données (locale ou distante). */
    val changeListeners = mutableListOf<(AppData) -> Unit>()
    /** Appelé seulement après une modification faite sur cet appareil. */
    val localListeners = mutableListOf<(AppData) -> Unit>()

    var dropbox = Dropbox("", null)
        private set

    // ------------------------------------------------------------ réglages

    var me: String
        get() = prefs.getString("me", "") ?: ""
        set(v) = prefs.edit().putString("me", v).apply()

    var theme: String
        get() = prefs.getString("theme", "auto") ?: "auto"
        set(v) = prefs.edit().putString("theme", v).apply()

    val themeFlow = MutableStateFlow("auto")

    fun setThemeMode(v: String) {
        theme = v
        themeFlow.value = v
    }

    var lastNotified: Long
        get() = prefs.getLong("lastNotified", 0)
        set(v) = prefs.edit().putLong("lastNotified", v).apply()

    var lastItemsNotified: Long
        get() = prefs.getLong("lastItemsNotified", 0)
        set(v) = prefs.edit().putLong("lastItemsNotified", v).apply()

    val connected get() = dropbox.connected

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        app = context.applicationContext
        prefs = app.getSharedPreferences("famille", Context.MODE_PRIVATE)
        Catalog.load(app)
        dropbox = Dropbox(prefs.getString("appKey", "") ?: "", prefs.getString("refresh", null))
        themeFlow.value = theme
        lastSync.value = prefs.getLong("lastSync", 0)
        val f = File(app.filesDir, "famille.json")
        _data.value = if (f.exists()) {
            runCatching { AppData.parse(f.readText()).canonical() }.getOrElse { AppData.initial() }
        } else AppData.initial().canonical()
        migrateRayons()
        Ops.applyRecurrence()
        syncState.value = if (connected) SyncState.IDLE else SyncState.OFF
        scope.launch {
            for (r in syncRequests) {
                delay(400)
                sync()
            }
        }
    }

    /**
     * Nouveau catalogue : les listes de départ jamais modifiées prennent les
     * nouveaux rayons ; les autres gardent leur ordre et reçoivent les rayons manquants.
     */
    private fun migrateRayons() {
        if (prefs.getInt("catalogVersion", 1) >= CATALOG_VERSION) return
        val d = _data.value
        _data.value = d.copy(lists = d.lists.map { l ->
            if (l.isTodo || l.deleted) return@map l
            val def = Catalog.defaultRayons(l.type)
            when {
                l.updatedAt <= 1 -> l.copy(rayons = def)
                else -> {
                    val missing = def.filter { it !in l.rayons }
                    if (missing.isEmpty()) l else l.copy(rayons = l.rayons + missing, updatedAt = nowMs())
                }
            }
        }).canonical()
        saveLocal()
        prefs.edit().putInt("catalogVersion", CATALOG_VERSION).apply()
    }

    private const val CATALOG_VERSION = 2

    private fun saveLocal() {
        val f = File(app.filesDir, "famille.json")
        val tmp = File(app.filesDir, "famille.json.tmp")
        tmp.writeText(_data.value.toJson().toString())
        tmp.renameTo(f)
    }

    /** Modifications locales pas encore envoyées (réseau absent, par exemple). */
    private var dirty: Boolean
        get() = prefs.getBoolean("dirty", false)
        set(v) = prefs.edit().putBoolean("dirty", v).apply()
    private var editCounter = 0L

    /**
     * Modifie les données : enregistré tout de suite sur l'appareil (aucune
     * attente du réseau), puis envoyé à la prochaine synchro possible.
     */
    fun update(f: (AppData) -> AppData) {
        synchronized(this) {
            _data.value = f(_data.value).canonical()
            saveLocal()
            editCounter++
            dirty = true
        }
        changeListeners.forEach { runCatching { it(_data.value) } }
        localListeners.forEach { runCatching { it(_data.value) } }
        requestSync()
    }

    /**
     * Données reçues d'un autre appareil sans passer par Dropbox (montre <->
     * téléphone en Bluetooth) : fusion comme une synchro.
     */
    fun mergeExternal(other: AppData) {
        val before: AppData
        val after: AppData
        synchronized(this) {
            before = _data.value
            after = merge(before, other.canonical())
            if (after == before) return
            _data.value = after
            saveLocal()
            editCounter++
            dirty = true
        }
        remoteListeners.forEach { runCatching { it(before, after) } }
        changeListeners.forEach { runCatching { it(after) } }
        requestSync()
    }

    fun json(): ByteArray = _data.value.toJson().toString().toByteArray()

    fun requestSync() {
        if (connected) syncRequests.trySend(Unit)
    }

    // ------------------------------------------------------------ synchro

    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        if (!connected) return@withContext false
        mutex.withLock {
            syncState.value = SyncState.SYNCING
            val startCounter = editCounter
            try {
                uploadPendingPhotos()
                for (attempt in 0 until 5) {
                    val remote = dropbox.download(DATA_FILE)
                    if (remote == null) {
                        val rev = dropbox.upload(DATA_FILE, _data.value.toJson().toString().toByteArray(), overwrite = false)
                        if (rev != null) break else continue
                    }
                    val remoteData = AppData.parse(remote.text).canonical()
                    val before = _data.value
                    val merged = merge(before, remoteData)
                    if (merged != before) {
                        synchronized(this@Store) {
                            // une modification locale a pu arriver pendant le téléchargement
                            _data.value = merge(_data.value, remoteData)
                            saveLocal()
                        }
                        remoteListeners.forEach { runCatching { it(before, _data.value) } }
                        changeListeners.forEach { runCatching { it(_data.value) } }
                    }
                    if (_data.value == remoteData) break
                    val rev = dropbox.upload(DATA_FILE, _data.value.toJson().toString().toByteArray(), rev = remote.rev)
                    if (rev != null) break
                    // conflit : l'autre appareil vient d'écrire, on recommence
                }
                Ops.applyRecurrence()
                synchronized(this@Store) { if (editCounter == startCounter) dirty = false }
                runCatching { dailyBackup() }
                runCatching { publishStatus() }
                lastSync.value = nowMs()
                prefs.edit().putLong("lastSync", lastSync.value).apply()
                syncState.value = SyncState.IDLE
                syncMessage.value = ""
                true
            } catch (e: Exception) {
                syncState.value = SyncState.ERROR
                syncMessage.value = e.message ?: e.javaClass.simpleName
                false
            }
        }
    }

    /**
     * Synchro « en direct » tant que l'appli est ouverte : Dropbox prévient
     * en quelques secondes quand l'autre appareil a modifié le fichier.
     */
    fun startLive(): Job = scope.launch {
        Ops.applyRecurrence()
        sync()
        var cursor: String? = null
        while (isActive) {
            if (!connected) { delay(5000); continue }
            try {
                // modifications faites hors réseau : on les envoie dès que possible
                if (dirty && !sync()) { delay(10_000); continue }
                if (cursor == null) cursor = dropbox.latestCursor()
                if (dropbox.longpoll(cursor)) {
                    cursor = null
                    sync()
                }
            } catch (e: Exception) {
                cursor = null
                delay(10_000)
            }
        }
    }

    // ------------------------------------------------------------ état des appareils

    /** "phone" ou "watch", et version de l'appli : renseignés au démarrage. */
    var deviceKind = "phone"
    var appVersion = ""

    val deviceId: String
        get() = prefs.getString("deviceId", null) ?: newId().also { prefs.edit().putString("deviceId", it).apply() }

    var lastWatchContact: Long
        get() = prefs.getLong("lastWatchContact", 0)
        set(v) = prefs.edit().putLong("lastWatchContact", v).apply()

    /**
     * Chaque appareil dépose son état dans Dropbox/etat (hors du fichier
     * principal : ne déclenche pas de synchro chez les autres). Au plus toutes les 5 min.
     */
    private fun publishStatus() {
        if (nowMs() - prefs.getLong("lastStatus", 0) < 5 * 60_000) return
        val j = JSONObject().put("id", deviceId).put("kind", deviceKind).put("me", me)
            .put("name", (if (deviceKind == "watch") "Montre de " else "Téléphone de ") + _data.value.memberName(me))
            .put("version", appVersion).put("sync", nowMs()).put("watch", lastWatchContact)
        dropbox.upload("/etat/$deviceId.json", j.toString().toByteArray(), overwrite = true)
        prefs.edit().putLong("lastStatus", nowMs()).apply()
    }

    /** État de tous les appareils (pour l'écran « État de la synchro »). */
    suspend fun deviceStatuses(): List<JSONObject> = withContext(Dispatchers.IO) {
        if (!connected) return@withContext emptyList()
        prefs.edit().putLong("lastStatus", 0).apply()
        runCatching { publishStatus() }
        dropbox.listFolder("/etat").filter { it.endsWith(".json") }.mapNotNull { p ->
            runCatching { JSONObject(dropbox.download(p)!!.text) }.getOrNull()
        }
    }

    /** Sauvegardes disponibles (chemins Dropbox), plus récentes d'abord. */
    suspend fun backups(): List<String> = withContext(Dispatchers.IO) {
        dropbox.listFolder("/Sauvegardes").filter { it.substringAfterLast('/').startsWith("famille_") }.reversed()
    }

    suspend fun readBackup(path: String): AppData = withContext(Dispatchers.IO) {
        AppData.parse(dropbox.download(path)?.text ?: throw DropboxException("Sauvegarde introuvable"))
    }

    // ------------------------------------------------------------ sauvegardes

    private const val KEEP_BACKUPS = 30

    /**
     * Une fois par jour : copie complète (listes, articles, prix, agenda) dans
     * Dropbox/Sauvegardes, plus un tableau des prix lisible dans Excel.
     * Les 30 dernières sauvegardes sont gardées.
     */
    private fun dailyBackup() {
        val day = java.time.LocalDate.now().toString()
        if (prefs.getString("lastBackup", "") == day) return
        val d = _data.value
        dropbox.upload("/Sauvegardes/famille_$day.json", d.toJson().toString(1).toByteArray(), overwrite = true)
        val csv = StringBuilder("\uFEFFListe;Produit;Rayon;Prix (€);Prix par magasin;Acheté (fois)\n")
        for (h in d.products.sortedWith(compareBy({ d.list(it.listId)?.position ?: 99 }, { norm(it.name) }))) {
            val l = d.list(h.listId)?.name ?: continue
            csv.append(listOf(l, h.name, h.rayon,
                if (h.hasPrice) String.format(java.util.Locale.FRENCH, "%.2f", h.price) else "",
                h.storePrices.entries.joinToString(" / ") { (k, v) -> String.format(java.util.Locale.FRENCH, "%s %.2f", k, v) },
                h.count.toString()).joinToString(";") { it.replace(";", ",") }).append("\n")
        }
        dropbox.upload("/Sauvegardes/prix.csv", csv.toString().toByteArray(), overwrite = true)
        val old = dropbox.listFolder("/Sauvegardes").filter { it.substringAfterLast('/').startsWith("famille_") }
        old.dropLast(KEEP_BACKUPS).forEach { runCatching { dropbox.delete(it) } }
        prefs.edit().putString("lastBackup", day).apply()
    }

    // ------------------------------------------------------------ connexion

    fun setAppKey(key: String) {
        dropbox = Dropbox(key.trim(), null)
        prefs.edit().putString("appKey", key.trim()).remove("refresh").apply()
        syncState.value = SyncState.OFF
    }

    suspend fun finishAuth(code: String) = withContext(Dispatchers.IO) {
        dropbox.finishAuth(code)
        prefs.edit().putString("refresh", dropbox.refreshToken).apply()
        syncState.value = SyncState.IDLE
        sync()
    }

    fun disconnect() {
        dropbox = Dropbox(dropbox.appKey, null)
        prefs.edit().remove("refresh").apply()
        syncState.value = SyncState.OFF
    }

    /** Code à coller sur l'autre téléphone pour partager la même connexion. */
    fun shareCode(): String = Base64.encodeToString(
        JSONObject().put("k", dropbox.appKey).put("r", dropbox.refreshToken).toString().toByteArray(),
        Base64.URL_SAFE or Base64.NO_WRAP,
    )

    fun importConnection(appKey: String, refresh: String) {
        dropbox = Dropbox(appKey, refresh)
        prefs.edit().putString("appKey", appKey).putString("refresh", refresh).apply()
        syncState.value = SyncState.IDLE
        requestSync()
    }

    fun importShareCode(code: String) {
        val j = JSONObject(String(Base64.decode(code.trim(), Base64.URL_SAFE)))
        importConnection(j.getString("k"), j.getString("r"))
    }

    // ------------------------------------------------------------ photos

    fun photoFile(name: String) = File(File(app.filesDir, "photos").apply { mkdirs() }, name)

    /** Enregistre une photo prise sur ce téléphone et la prépare pour Dropbox. */
    fun addLocalPhoto(name: String, jpeg: ByteArray) {
        photoFile(name).writeBytes(jpeg)
        val set = prefs.getStringSet("pendingPhotos", emptySet())!!.toMutableSet()
        set += name
        prefs.edit().putStringSet("pendingPhotos", set).apply()
    }

    private fun uploadPendingPhotos() {
        val set = prefs.getStringSet("pendingPhotos", emptySet())!!.toMutableSet()
        for (name in set.toList()) {
            val f = photoFile(name)
            if (f.exists()) dropbox.upload("/photos/$name", f.readBytes(), overwrite = true)
            set -= name
            prefs.edit().putStringSet("pendingPhotos", set).apply()
        }
    }

    /** Photo d'un article : locale, sinon téléchargée depuis Dropbox. */
    suspend fun photo(name: String): File? = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext null
        val f = photoFile(name)
        if (f.exists()) return@withContext f
        if (!connected) return@withContext null
        runCatching { dropbox.download("/photos/$name")?.bytes?.let { f.writeBytes(it); f } }.getOrNull()
    }
}

/** Ordre stable des éléments : deux appareils qui ont les mêmes données ont le même fichier. */
fun AppData.canonical() = AppData(
    members = members.sortedBy { it.id },
    lists = lists.sortedBy { it.id },
    items = items.sortedBy { it.id },
    hist = hist.sortedBy { it.key },
    events = events.sortedBy { it.id },
    buys = buys.sortedBy { it.id },
    recipes = recipes.sortedBy { it.id },
    menu = menu.sortedBy { it.id },
    shared = shared,
    extra = extra,
)
