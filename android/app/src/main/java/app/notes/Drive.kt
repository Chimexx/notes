package app.notes

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class AuthExpired : IOException("Sign-in expired")

/** Minimal Google Drive v3 client over HttpURLConnection. */
class DriveApi(private val token: String) {
    data class RFile(val id: String, val name: String, val modified: String)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun call(method: String, url: String, contentType: String? = null, body: ByteArray? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        // HttpURLConnection has no PATCH, so Drive's method override header is used.
        if (method == "PATCH") { c.requestMethod = "POST"; c.setRequestProperty("X-HTTP-Method-Override", "PATCH") }
        else c.requestMethod = method
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", contentType ?: "application/json")
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code == 401) throw AuthExpired()
        if (code !in 200..299) throw IOException("Drive error $code: ${text.take(200)}")
        return text
    }

    fun folderId(): String {
        val q = "name = 'Notes' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val found = JSONObject(call("GET", "https://www.googleapis.com/drive/v3/files?q=${enc(q)}&fields=files(id)&pageSize=1"))
            .getJSONArray("files")
        if (found.length() > 0) return found.getJSONObject(0).getString("id")
        val meta = JSONObject().put("name", "Notes").put("mimeType", "application/vnd.google-apps.folder")
        return JSONObject(call("POST", "https://www.googleapis.com/drive/v3/files?fields=id", "application/json", meta.toString().toByteArray()))
            .getString("id")
    }

    /** False when the folder is in Drive's trash or gone for good. */
    fun alive(id: String): Boolean = try {
        !JSONObject(call("GET", "https://www.googleapis.com/drive/v3/files/$id?fields=trashed")).optBoolean("trashed")
    } catch (e: java.io.IOException) { if (e.message?.contains("404") == true) false else throw e }

    fun list(folder: String): List<RFile> {
        val out = ArrayList<RFile>()
        var page: String? = null
        do {
            val q = "'$folder' in parents and trashed = false"
            var url = "https://www.googleapis.com/drive/v3/files?q=${enc(q)}&fields=nextPageToken,files(id,name,modifiedTime)&pageSize=1000"
            if (page != null) url += "&pageToken=${enc(page)}"
            val j = JSONObject(call("GET", url))
            val arr = j.getJSONArray("files")
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                out.add(RFile(f.getString("id"), f.getString("name"), f.getString("modifiedTime")))
            }
            page = if (j.has("nextPageToken")) j.getString("nextPageToken") else null
        } while (page != null)
        return out
    }

    fun download(id: String): String = call("GET", "https://www.googleapis.com/drive/v3/files/$id?alt=media")

    fun create(folder: String, name: String, content: String, mime: String = "text/markdown"): RFile {
        val b = "notes_boundary_7f3a"
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(folder)).toString()
        val body = ("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$b\r\nContent-Type: $mime; charset=UTF-8\r\n\r\n$content\r\n--$b--").toByteArray()
        val j = JSONObject(call("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime",
            "multipart/related; boundary=$b", body))
        return RFile(j.getString("id"), name, j.getString("modifiedTime"))
    }

    fun update(id: String, name: String, content: String, mime: String = "text/markdown"): RFile {
        val j = JSONObject(call("PATCH", "https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media&fields=id,modifiedTime",
            "$mime; charset=UTF-8", content.toByteArray()))
        return RFile(j.getString("id"), name, j.getString("modifiedTime"))
    }

    /** Raw bytes of a file, for pictures and PDFs. */
    fun downloadBytes(id: String): ByteArray {
        val c = URL("https://www.googleapis.com/drive/v3/files/$id?alt=media").openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 60000
        c.setRequestProperty("Authorization", "Bearer $token")
        val code = c.responseCode
        if (code == 401) throw AuthExpired()
        if (code !in 200..299) throw IOException("Drive error $code")
        return c.inputStream.use { it.readBytes() }
    }

    fun createBytes(folder: String, name: String, bytes: ByteArray, mime: String): RFile {
        val b = "notes_boundary_7f3a"
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(folder)).toString()
        val out = java.io.ByteArrayOutputStream()
        out.write("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: $mime\r\n\r\n".toByteArray())
        out.write(bytes)
        out.write("\r\n--$b--".toByteArray())
        val j = JSONObject(call("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime",
            "multipart/related; boundary=$b", out.toByteArray()))
        return RFile(j.getString("id"), name, j.getString("modifiedTime"))
    }

    fun delete(id: String) {
        try { call("DELETE", "https://www.googleapis.com/drive/v3/files/$id") }
        catch (e: IOException) { if (e.message?.contains("Drive error 404") != true) throw e }
    }
}

/** The note <-> Markdown file mapping. See shared/SYNC_FORMAT.md. */
object NoteFile {
    fun format(n: Note): String = buildString {
        append("---\n")
        append("title: ").append(JSONObject.quote(n.title)).append('\n')
        append("notebook: ").append(n.notebookId ?: "").append('\n')
        append("label: ").append(n.label).append('\n')
        append("paper: ").append(n.paper).append('\n')
        append("favorite: ").append(n.favorite).append('\n')
        append("quick: ").append(n.quick).append('\n')
        append("locked: ").append(n.locked).append('\n')
        append("tags: ").append(n.tags).append('\n')
        append("trashed: ").append(n.trashedAt?.toString() ?: "").append('\n')
        append("created: ").append(n.createdAt).append('\n')
        append("updated: ").append(n.updatedAt).append('\n')
        append("---\n\n")
        append(n.body)
    }

    fun parse(id: String, text: String): Note? {
        if (!text.startsWith("---\n")) return null
        val end = text.indexOf("\n---\n", 3)
        if (end < 0) return null
        val head = text.substring(4, end)
        var body = text.substring(end + 5)
        if (body.startsWith("\n")) body = body.substring(1)
        val m = HashMap<String, String>()
        for (l in head.lines()) {
            val i = l.indexOf(':')
            if (i > 0) m[l.substring(0, i).trim()] = l.substring(i + 1).trim()
        }
        val rawTitle = m["title"] ?: ""
        val title = if (rawTitle.startsWith("\"")) (JSONTokener(rawTitle).nextValue() as? String ?: "") else rawTitle
        val now = System.currentTimeMillis()
        return Note(
            id = id, title = title, body = body,
            notebookId = m["notebook"]?.ifBlank { null },
            label = m["label"]?.toIntOrNull() ?: 0,
            paper = m["paper"]?.toIntOrNull() ?: 0,
            favorite = m["favorite"] == "true",
            quick = m["quick"] == "true",
            locked = m["locked"] == "true",
            tags = m["tags"] ?: "",
            trashedAt = m["trashed"]?.toLongOrNull(),
            createdAt = m["created"]?.toLongOrNull() ?: now,
            updatedAt = m["updated"]?.toLongOrNull() ?: now,
        )
    }
}
