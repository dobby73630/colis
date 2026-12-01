package fr.cedric.famille.core

import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class DropboxException(msg: String) : IOException(msg)

class HttpResult(val code: Int, val body: ByteArray, val headers: Map<String, String>) {
    val text get() = String(body, Charsets.UTF_8)
}

fun http(
    url: String,
    method: String = "POST",
    headers: Map<String, String> = emptyMap(),
    body: ByteArray? = null,
    timeoutMs: Int = 20_000,
): HttpResult {
    val c = URL(url).openConnection() as HttpURLConnection
    c.requestMethod = method
    c.connectTimeout = 15_000
    c.readTimeout = timeoutMs
    c.setRequestProperty("User-Agent", "FamilleApp/1.0 (Android)")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    if (body != null) {
        c.doOutput = true
        c.outputStream.use { it.write(body) }
    }
    val code = c.responseCode
    val stream = if (code in 200..299) c.inputStream else c.errorStream
    val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
    val h = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }
        .mapValues { it.value.firstOrNull() ?: "" }
    c.disconnect()
    return HttpResult(code, bytes, h)
}

/** L'en-tête Dropbox-API-Arg doit être en ASCII : les accents sont échappés. */
private fun asciiJson(o: JSONObject): String {
    val s = o.toString()
    val sb = StringBuilder()
    for (ch in s) if (ch.code < 128) sb.append(ch) else sb.append(String.format("\\u%04x", ch.code))
    return sb.toString()
}

private fun b64url(b: ByteArray) =
    Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

/**
 * Accès Dropbox minimal : connexion OAuth (PKCE, sans serveur) et fichiers
 * dans le dossier de l'application (Applications/<nom de l'appli Dropbox>).
 */
class Dropbox(var appKey: String, var refreshToken: String?) {
    private var accessToken: String? = null
    private var expires = 0L
    private var verifier: String? = null

    val connected get() = appKey.isNotBlank() && !refreshToken.isNullOrBlank()

    fun authorizeUrl(): String {
        val rnd = ByteArray(48).also { SecureRandom().nextBytes(it) }
        verifier = b64url(rnd)
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier!!.toByteArray()))
        return "https://www.dropbox.com/oauth2/authorize?client_id=" + URLEncoder.encode(appKey, "UTF-8") +
            "&response_type=code&code_challenge=$challenge&code_challenge_method=S256&token_access_type=offline"
    }

    private fun form(vararg p: Pair<String, String>) =
        p.joinToString("&") { it.first + "=" + URLEncoder.encode(it.second, "UTF-8") }.toByteArray()

    fun finishAuth(code: String) {
        val v = verifier ?: throw DropboxException("Ouvre d'abord la page de connexion Dropbox.")
        val r = http(
            "https://api.dropboxapi.com/oauth2/token",
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            body = form("code" to code.trim(), "grant_type" to "authorization_code",
                "code_verifier" to v, "client_id" to appKey),
        )
        if (r.code != 200) throw DropboxException("Connexion refusée par Dropbox (${r.code}) : ${r.text}")
        val j = JSONObject(r.text)
        refreshToken = j.optString("refresh_token")
        accessToken = j.optString("access_token")
        expires = nowMs() + (j.optLong("expires_in", 3600) - 60) * 1000
    }

    @Synchronized
    private fun token(): String {
        accessToken?.let { if (nowMs() < expires) return it }
        val r = http(
            "https://api.dropboxapi.com/oauth2/token",
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            body = form("grant_type" to "refresh_token", "refresh_token" to (refreshToken ?: ""),
                "client_id" to appKey),
        )
        if (r.code != 200) throw DropboxException("Session Dropbox expirée (${r.code}). Reconnecte-toi dans les réglages.")
        val j = JSONObject(r.text)
        accessToken = j.getString("access_token")
        expires = nowMs() + (j.optLong("expires_in", 3600) - 60) * 1000
        return accessToken!!
    }

    class Remote(val bytes: ByteArray, val rev: String?) {
        val text get() = String(bytes, Charsets.UTF_8)
    }

    /** Télécharge un fichier ; null s'il n'existe pas. */
    fun download(path: String): Remote? {
        val r = http(
            "https://content.dropboxapi.com/2/files/download",
            headers = mapOf(
                "Authorization" to "Bearer ${token()}",
                "Dropbox-API-Arg" to asciiJson(JSONObject().put("path", path)),
            ),
            body = null,
            timeoutMs = 60_000,
        )
        if (r.code == 409) return null
        if (r.code != 200) throw DropboxException("Lecture Dropbox impossible (${r.code})")
        val meta = runCatching { JSONObject(r.headers["dropbox-api-result"] ?: "{}") }.getOrNull()
        return Remote(r.body, meta?.optString("rev"))
    }

    /**
     * Envoie un fichier. Avec `rev`, Dropbox refuse l'envoi si le fichier a été
     * modifié entre-temps par l'autre appareil : retourne alors null.
     */
    fun upload(path: String, bytes: ByteArray, rev: String? = null, overwrite: Boolean = rev == null): String? {
        val mode: Any = when {
            rev != null -> JSONObject().put(".tag", "update").put("update", rev)
            overwrite -> "overwrite"
            else -> "add"
        }
        val r = http(
            "https://content.dropboxapi.com/2/files/upload",
            headers = mapOf(
                "Authorization" to "Bearer ${token()}",
                "Content-Type" to "application/octet-stream",
                "Dropbox-API-Arg" to asciiJson(JSONObject().put("path", path).put("mode", mode).put("mute", true)),
            ),
            body = bytes,
            timeoutMs = 60_000,
        )
        if (r.code == 409) return null
        if (r.code != 200) throw DropboxException("Envoi Dropbox impossible (${r.code})")
        return JSONObject(r.text).optString("rev")
    }

    fun delete(path: String) {
        http(
            "https://api.dropboxapi.com/2/files/delete_v2",
            headers = mapOf("Authorization" to "Bearer ${token()}", "Content-Type" to "application/json"),
            body = JSONObject().put("path", path).toString().toByteArray(),
        )
    }

    /** Fichiers d'un dossier de l'appli (chemins), triés par nom. */
    fun listFolder(path: String): List<String> {
        val r = http(
            "https://api.dropboxapi.com/2/files/list_folder",
            headers = mapOf("Authorization" to "Bearer ${token()}", "Content-Type" to "application/json"),
            body = JSONObject().put("path", path).toString().toByteArray(),
        )
        if (r.code == 409) return emptyList()
        if (r.code != 200) throw DropboxException("Lecture du dossier Dropbox impossible (${r.code})")
        val arr = JSONObject(r.text).optJSONArray("entries") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it).optString("path_display") }.sorted()
    }

    /** Curseur du dossier racine de l'appli, pour être prévenu des changements. */
    fun latestCursor(): String {
        val r = http(
            "https://api.dropboxapi.com/2/files/list_folder/get_latest_cursor",
            headers = mapOf("Authorization" to "Bearer ${token()}", "Content-Type" to "application/json"),
            body = JSONObject().put("path", "").put("recursive", false).toString().toByteArray(),
        )
        if (r.code != 200) throw DropboxException("Dropbox indisponible (${r.code})")
        return JSONObject(r.text).getString("cursor")
    }

    /**
     * Attend (jusqu'à ~30 s) un changement dans le dossier. Retourne true si
     * quelque chose a changé. Pas besoin de jeton pour cet appel.
     */
    fun longpoll(cursor: String): Boolean {
        val r = http(
            "https://notify.dropboxapi.com/2/files/list_folder/longpoll",
            headers = mapOf("Content-Type" to "application/json"),
            body = JSONObject().put("cursor", cursor).put("timeout", 30).toString().toByteArray(),
            timeoutMs = 45_000,
        )
        if (r.code != 200) throw DropboxException("Dropbox indisponible (${r.code})")
        val j = JSONObject(r.text)
        val backoff = j.optLong("backoff", 0)
        if (backoff > 0) Thread.sleep(backoff * 1000)
        return j.optBoolean("changes")
    }
}
