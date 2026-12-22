package fr.cedric.famille

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import fr.cedric.famille.core.Store
import fr.cedric.famille.core.http
import fr.cedric.famille.core.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Produit trouvé dans Open Food Facts à partir de son code-barres. */
data class OffProduct(val code: String, val name: String, val brand: String, val nutri: String, val imageUrl: String) {
    val label get() = if (brand.isNotBlank() && !name.contains(brand, ignoreCase = true)) "$name ($brand)" else name
}

object Scan {
    /** Lit le code-barres sur une photo (sur le téléphone, sans internet). */
    suspend fun read(ctx: Context, uri: Uri): String? {
        val img = InputImage.fromFilePath(ctx, uri)
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
            ).build()
        )
        val codes = scanner.process(img).await()
        scanner.close()
        return codes.firstNotNullOfOrNull { it.rawValue }
    }

    /** Fiche produit Open Food Facts (base libre, sans compte). */
    suspend fun lookup(code: String): OffProduct? = withContext(Dispatchers.IO) {
        val r = http(
            "https://world.openfoodfacts.org/api/v2/product/$code.json?fields=product_name,product_name_fr,brands,nutriscore_grade,image_front_small_url",
            method = "GET", headers = mapOf("User-Agent" to "FamilleApp/1.0 (Android)"), timeoutMs = 20_000,
        )
        if (r.code != 200) return@withContext null
        val j = JSONObject(r.text)
        if (j.optInt("status") != 1) return@withContext null
        val p = j.optJSONObject("product") ?: return@withContext null
        val name = p.optString("product_name_fr").ifBlank { p.optString("product_name") }
        if (name.isBlank()) return@withContext null
        OffProduct(code, name.trim(), p.optString("brands").substringBefore(",").trim(),
            p.optString("nutriscore_grade").uppercase().takeIf { it.length == 1 } ?: "", p.optString("image_front_small_url"))
    }

    /** Vignette très légère (240 px, ~10 Ko), synchronisée avec l'autre téléphone. */
    private fun thumb(bmp: android.graphics.Bitmap): String {
        val s = 240f / maxOf(bmp.width, bmp.height)
        val small = if (s < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, out)
        val name = "t_" + newId() + ".jpg"
        Store.addLocalPhoto(name, out.toByteArray())
        return name
    }

    /** Vignette à partir de la photo du produit d'Open Food Facts. */
    suspend fun savePhoto(url: String): String? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        runCatching {
            val r = http(url, method = "GET", timeoutMs = 20_000)
            val bmp = if (r.code == 200) BitmapFactory.decodeByteArray(r.body, 0, r.body.size) else null
            bmp?.let { thumb(it) }
        }.getOrNull()
    }

    /** Vignette à partir de la photo prise pour le scan (si le produit n'a pas de photo connue). */
    suspend fun thumbFromShot(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val o = BitmapFactory.Options().apply { inSampleSize = 8 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)?.let { thumb(it) }
        }.getOrNull()
    }
}
