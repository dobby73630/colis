package fr.cedric.famille

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import fr.cedric.famille.core.Ops
import fr.cedric.famille.core.Store
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** Ce que fait un code lu. */
enum class ScanMode(val label: String, val hint: String) {
    ADD("Ajouter", "Chaque produit passé s'ajoute à la liste (2e passage = quantité +1)."),
    CART("Caddie", "Chaque produit passé est coché : comme à la caisse, en remplissant le caddie."),
    REF("Référencer", "Enregistre seulement le produit (photo, Nutri-Score) dans Mes produits, sans l'ajouter."),
}

/** Une ligne de la session de scan. */
data class ScanEntry(
    val code: String, val name: String = "", val thumb: String = "", val nutri: String = "",
    val status: String = "Recherche…", val count: Int = 1, val unknown: Boolean = false,
)

/**
 * Suivi des codes vus par la caméra : un code n'est pris qu'après deux images
 * de suite (évite les erreurs de lecture), puis ignoré tant qu'il reste devant
 * l'objectif. On le repasse en l'écartant un instant, comme à la caisse.
 */
class CodeGate(private val absentMs: Long = 1200) {
    private var candidate = ""
    private val lastSeen = HashMap<String, Long>()
    private val locked = HashSet<String>()

    /** Codes de l'image courante -> codes à traiter maintenant. */
    fun feed(codes: List<String>, now: Long): List<String> {
        // déverrouille les codes absents depuis un moment
        locked.removeAll { (now - (lastSeen[it] ?: 0)) > absentMs }
        val out = mutableListOf<String>()
        for (c in codes.distinct()) {
            val stable = c == candidate || codes.count { it == c } > 1 || lastSeen[c]?.let { now - it < 400 } == true
            lastSeen[c] = now
            if (c in locked) continue
            if (stable) { locked += c; out += c } else candidate = c
        }
        return out
    }
}

@Composable
fun LiveScanScreen(listId: String, store: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) perm.launch(Manifest.permission.CAMERA) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FamilleTheme { LiveScanContent(listId, store, camera = granted, onClose = onClose, onAskPermission = { perm.launch(Manifest.permission.CAMERA) }) }
    }
}

@Composable
fun LiveScanContent(
    listId: String, store: String?, camera: Boolean, onClose: () -> Unit, onAskPermission: () -> Unit = {},
    initial: List<ScanEntry> = emptyList(),
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("scan", Context.MODE_PRIVATE) }
    var mode by remember { mutableStateOf(runCatching { ScanMode.valueOf(prefs.getString("mode", "ADD")!!) }.getOrDefault(ScanMode.ADD)) }
    var torch by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf(prefs.getBoolean("sound", true)) }
    val entries = remember { mutableStateListOf<ScanEntry>().apply { addAll(initial) } }
    var naming by remember { mutableStateOf<ScanEntry?>(null) }
    var cam by remember { mutableStateOf<Camera?>(null) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    val list = Store.data.value.list(listId)

    fun feedback(ok: Boolean) {
        if (sound) tone?.startTone(if (ok) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_NACK, 120)
        runCatching { ctx.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(if (ok) 35 else 120, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    fun upsert(e: ScanEntry) {
        val i = entries.indexOfFirst { it.code == e.code }
        if (i >= 0) entries.removeAt(i)
        entries.add(0, e)
    }

    /** Applique le mode au produit reconnu ; renvoie le texte d'état. */
    fun apply(name: String): String = when (mode) {
        ScanMode.ADD -> Ops.scanAdd(listId, name, store).let { if (it > 1) "Dans la liste · quantité $it" else "Ajouté à la liste" }
        ScanMode.CART -> if (Ops.scanCheck(listId, name, store)) "Coché ✓" else "Pas dans la liste : ajouté et coché"
        ScanMode.REF -> "Référencé dans Mes produits"
    }

    fun onCode(code: String) {
        val prev = entries.firstOrNull { it.code == code }
        val known = Store.data.value.byBarcode(code)
        if (known != null) {
            if (known.listId != listId) Ops.saveScanned(listId, known.name, code, known.thumb, known.nutri)
            val st = apply(known.name)
            feedback(true)
            upsert(ScanEntry(code, known.name, known.thumb, known.nutri, st, (prev?.count ?: 0) + 1))
            return
        }
        if (prev?.unknown == true) { feedback(false); return }
        feedback(true)
        upsert(ScanEntry(code))
        scope.launch {
            val p = runCatching { Scan.lookup(code) }.getOrNull()
            if (p == null) {
                upsert(ScanEntry(code, status = "Inconnu · toucher pour le nommer", unknown = true))
                feedback(false)
                return@launch
            }
            val th = Scan.savePhoto(p.imageUrl) ?: ""
            Ops.saveScanned(listId, p.label, code, th, p.nutri)
            upsert(ScanEntry(code, p.label, th, p.nutri, apply(p.label)))
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // ---- caméra
        Box(Modifier.fillMaxWidth().weight(0.9f).background(Color.Black)) {
            if (camera) CameraView(onCodes = { codes -> codes.forEach { onCode(it) } }, onCamera = { cam = it })
            else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("La caméra n'est pas autorisée.", color = Color.White)
                TextButton(onClick = onAskPermission) { Text("Autoriser la caméra") }
            }
            // viseur
            Box(
                Modifier.align(Alignment.Center).fillMaxWidth(0.78f).height(120.dp)
                    .border(3.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp)),
            )
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f))) {
                    Icon(Icons.Default.Close, "Fermer", tint = Color.White)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Scan continu" + (list?.let { " · ${it.name}" } ?: "") + (store?.let { " · $it" } ?: ""),
                    color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Pill(if (sound) "Son" else "Muet", sound) { sound = !sound; prefs.edit().putBoolean("sound", sound).apply() }
                Spacer(Modifier.width(6.dp))
                Pill("Lampe", torch) { torch = !torch; cam?.cameraControl?.enableTorch(torch) }
            }
            Text(
                "Passe les codes-barres devant le cadre, sans rien toucher",
                color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // ---- mode
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ScanMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m, onClick = { mode = m; prefs.edit().putString("mode", m.name).apply() },
                        shape = SegmentedButtonDefaults.itemShape(i, ScanMode.entries.size),
                    ) { Text(m.label, maxLines = 1) }
                }
            }
            Text(mode.hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        HorizontalDivider()
        // ---- session
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (entries.isEmpty()) item {
                Text("Les produits passés s'afficheront ici.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
            }
            items(entries, key = { it.code }) { e ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = e.unknown) { naming = e }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        if (e.thumb.isNotBlank()) PhotoThumb(e.thumb, 44)
                        else Text(if (e.unknown) "?" else e.name.take(1).ifBlank { "…" }, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name.ifBlank { "Code ${e.code}" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            e.status, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (e.unknown) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (e.nutri.isNotBlank()) Text(
                        e.nutri, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(nutriColor(e.nutri)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    if (mode == ScanMode.ADD && e.name.isNotBlank() && !e.unknown) TextButton(onClick = {
                        Ops.scanRemove(listId, e.name)
                        val i = entries.indexOfFirst { it.code == e.code }
                        if (i >= 0) entries[i] = e.copy(status = "Retiré une unité", count = (e.count - 1).coerceAtLeast(0))
                    }) { Text("−1") }
                }
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${entries.count { !it.unknown && it.name.isNotBlank() }} produit(s) passé(s)",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            Button(onClick = onClose) { Text("Terminé") }
        }
    }

    naming?.let { e ->
        var nm by remember(e.code) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text("Nommer ce produit") },
            text = {
                Column {
                    Text("Code ${e.code} inconnu d'Open Food Facts. Il sera reconnu aux prochains passages.", fontSize = 13.sp)
                    OutlinedTextField(nm, { nm = it }, singleLine = true, placeholder = { Text("Nom du produit") }, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = nm.isNotBlank(), onClick = {
                    val n = nm.trim().replaceFirstChar { it.uppercase() }
                    Ops.saveScanned(listId, n, e.code, "", "")
                    upsert(e.copy(name = n, unknown = false, status = apply(n)))
                    naming = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (on) Color.White else Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/** Aperçu caméra + lecture des codes-barres en continu (ML Kit, sur le téléphone). */
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraView(onCodes: (List<String>) -> Unit, onCamera: (Camera) -> Unit) {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val gate = remember { CodeGate() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_CODE_128,
            ).build(),
        )
    }
    val latest by rememberUpdatedState(onCodes)
    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
            scanner.close(); executor.shutdown()
        }
    }
    AndroidView(factory = { c ->
        val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val img = proxy.image
                if (img == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes ->
                        val ready = gate.feed(codes.mapNotNull { it.rawValue }.filter { it.length >= 6 }, System.currentTimeMillis())
                        if (ready.isNotEmpty()) latest(ready)
                    }
                    .addOnCompleteListener { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                onCamera(provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
            }
        }, ContextCompat.getMainExecutor(c))
        view
    }, modifier = Modifier.fillMaxSize())
}
