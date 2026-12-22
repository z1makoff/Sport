package com.z1makoff.sport.backup

import com.z1makoff.sport.core.RemoteFile
import com.z1makoff.sport.core.mediaSha256
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** The access token was rejected; get a fresh one and try again. */
class DriveAuthException(message: String) : IOException(message)

/**
 * The few Google Drive v3 REST calls the backup needs, over plain HttpURLConnection.
 * Scope is drive.file: the app sees only the files it created itself, nothing else
 * in the user's Drive. Files in Drive never show up in Google Photos.
 */
class DriveApi(private val token: String) {
    private val api = "https://www.googleapis.com/drive/v3"
    private val upload = "https://www.googleapis.com/upload/drive/v3"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun quote(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun open(url: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
        }

    private fun check(c: HttpURLConnection): HttpURLConnection {
        val code = c.responseCode
        if (code == 401) throw DriveAuthException("Drive: 401")
        if (code !in 200..299) {
            val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
            c.disconnect()
            throw IOException("Drive: HTTP $code ${body.take(300)}")
        }
        return c
    }

    private fun json(c: HttpURLConnection): JSONObject =
        check(c).let { conn -> conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }.also { conn.disconnect() } }

    private fun sendJson(c: HttpURLConnection, body: JSONObject): HttpURLConnection = c.apply {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        outputStream.use { it.write(body.toString().toByteArray()) }
    }

    /** E-mail of the connected Google account. */
    fun accountEmail(): String? =
        runCatching { json(open("$api/about?fields=user(emailAddress)")).getJSONObject("user").optString("emailAddress") }
            .getOrNull()?.takeIf { it.isNotBlank() }

    /** All files in [folderId] (one level), following pages. */
    fun list(folderId: String, foldersOnly: Boolean = false): List<RemoteFile> {
        val out = ArrayList<RemoteFile>()
        var page: String? = null
        var q = "${quote(folderId)} in parents and trashed = false"
        if (foldersOnly) q += " and mimeType = 'application/vnd.google-apps.folder'"
        do {
            var url = "$api/files?q=${enc(q)}&spaces=drive&pageSize=1000&fields=${enc("nextPageToken,files(id,name,size,sha256Checksum)")}"
            if (page != null) url += "&pageToken=${enc(page)}"
            val res = json(open(url))
            val files = res.optJSONArray("files")
            if (files != null) for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                out += RemoteFile(
                    f.getString("id"), f.getString("name"), f.optLong("size", 0L),
                    f.optString("sha256Checksum").takeIf { it.length == 64 }?.lowercase(),
                )
            }
            page = res.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (page != null)
        return out
    }

    /** Finds a folder this app created, or creates it. [parent] null = root of My Drive. */
    fun folder(name: String, parent: String?): String {
        var q = "name = ${quote(name)} and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        q += if (parent != null) " and ${quote(parent)} in parents" else " and 'root' in parents"
        val res = json(open("$api/files?q=${enc(q)}&spaces=drive&fields=${enc("files(id)")}"))
        val files = res.optJSONArray("files")
        if (files != null && files.length() > 0) return files.getJSONObject(0).getString("id")
        val meta = JSONObject().put("name", name).put("mimeType", "application/vnd.google-apps.folder")
        if (parent != null) meta.put("parents", org.json.JSONArray().put(parent))
        return json(sendJson(open("$api/files?fields=id", "POST"), meta)).getString("id")
    }

    /** Uploads [file] as a new Drive file (resumable upload, works for big videos). Returns its id. */
    fun uploadFile(
        folderId: String, name: String, file: File, mime: String = mimeOf(name),
        expectedSha256: String? = null,
    ): String {
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(folderId))
        val start = open("$upload/files?uploadType=resumable&fields=id,sha256Checksum", "POST").apply {
            setRequestProperty("X-Upload-Content-Type", mime)
            setRequestProperty("X-Upload-Content-Length", file.length().toString())
        }
        sendJson(start, meta)
        check(start)
        val location = start.getHeaderField("Location") ?: throw IOException("Drive: no upload location")
        start.disconnect()

        val put = (URL(location).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 20_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", mime)
            setFixedLengthStreamingMode(file.length())
        }
        put.outputStream.use { out -> file.inputStream().use { it.copyTo(out, 64 * 1024) } }
        val uploaded = json(put)
        val id = uploaded.getString("id")
        if (expectedSha256 != null && !expectedSha256.equals(uploaded.optString("sha256Checksum"), ignoreCase = true)) {
            // The file may have changed after the manifest was prepared.
            runCatching { delete(id) }
            throw IOException("Не удалось подтвердить целостность файла $name в Google Drive")
        }
        return id
    }

    /** Streams a file's content into [dest] (via a temporary file, so a broken download leaves nothing). */
    fun download(file: RemoteFile, dest: File) {
        val c = check(open("$api/files/${enc(file.id)}?alt=media").apply { readTimeout = 120_000 })
        dest.parentFile?.mkdirs()
        val tmp = File(dest.path + ".part")
        try {
            c.inputStream.use { input: InputStream -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
            if (tmp.length() != file.size || (file.sha256 != null && !file.sha256.equals(mediaSha256(tmp), ignoreCase = true))) {
                throw IOException("Повреждён файл резервной копии ${file.name}")
            }
            if (!tmp.renameTo(dest)) throw IOException("Cannot write ${dest.name}")
        } finally {
            c.disconnect()
            tmp.delete()
        }
    }

    fun delete(id: String) {
        val c = open("$api/files/${enc(id)}", "DELETE")
        val code = c.responseCode
        c.disconnect()
        if (code == 401) throw DriveAuthException("Drive: 401")
        if (code !in 200..299 && code != 404) throw IOException("Drive: HTTP $code on delete")
    }

    companion object {
        fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "mp4" -> "video/mp4"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "zip" -> "application/zip"
            "json" -> "application/json"
            else -> "application/octet-stream"
        }
    }
}
