package app.notes

import android.content.Context
import android.content.IntentSender
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.Scopes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

sealed interface TokenResult {
    data class Ok(val token: String, val email: String?) : TokenResult
    data class NeedsUi(val sender: IntentSender) : TokenResult
    data class Failed(val message: String) : TokenResult
}

object GoogleAuth {
    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file"), Scope(Scopes.EMAIL)))
        .build()

    suspend fun token(ctx: Context): TokenResult = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(ctx).authorize(request())
            .addOnSuccessListener { res ->
                val pi = res.pendingIntent
                if (res.hasResolution() && pi != null) cont.resume(TokenResult.NeedsUi(pi.intentSender))
                else {
                    val t = res.accessToken
                    if (t == null) cont.resume(TokenResult.Failed("No access token"))
                    else cont.resume(TokenResult.Ok(t, res.toGoogleSignInAccount()?.email))
                }
            }
            .addOnFailureListener { cont.resume(TokenResult.Failed(it.message ?: "Google sign-in failed")) }
    }
}

object Sync {
    var status by mutableStateOf("Not signed in")
    var email by mutableStateOf<String?>(null)
    var signedIn by mutableStateOf(false)
    var syncing by mutableStateOf(false)

    /** Set by MainActivity: starts Google's consent screen. */
    var launchAuth: ((IntentSender) -> Unit)? = null

    private val mutex = Mutex()
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private lateinit var prefs: android.content.SharedPreferences
    lateinit var appCtx: Context

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        prefs = ctx.applicationContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
        signedIn = prefs.getBoolean("signed_in", false)
        email = prefs.getString("email", null)
        status = if (signedIn) "Waiting to sync" else "Not signed in"
    }

    fun kick() { kicks.trySend(Unit) }

    fun onAuthorized(mail: String?) {
        signedIn = true
        if (mail != null) email = mail
        prefs.edit().putBoolean("signed_in", true).putString("email", email).apply()
        status = "Syncing…"
        kick()
    }

    /** Signs out and takes Notes' access to the Google account away, so signing in again needs the account chooser and consent. */
    fun signOut(ctx: Context) {
        val mail = email
        if (mail != null) {
            try {
                val req = com.google.android.gms.auth.api.identity.RevokeAccessRequest.builder()
                    .setAccount(android.accounts.Account(mail, "com.google"))
                    .setScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file"), Scope(Scopes.EMAIL)))
                    .build()
                Identity.getAuthorizationClient(ctx).revokeAccess(req)
            } catch (_: Exception) {}
        }
        signedIn = false
        email = null
        prefs.edit().clear().apply()
        status = "Not signed in"
    }

    suspend fun signIn(ctx: Context) {
        when (val t = GoogleAuth.token(ctx)) {
            is TokenResult.Ok -> onAuthorized(t.email)
            is TokenResult.NeedsUi -> launchAuth?.invoke(t.sender)
            is TokenResult.Failed -> status = t.message
        }
    }

    /** Runs while the app is on screen: push soon after edits, poll every 15 s. */
    suspend fun loop(ctx: Context) {
        while (true) {
            withTimeoutOrNull(15_000) { kicks.receive(); delay(2_000) }
            if (signedIn) syncNow(ctx)
        }
    }

    /** Returns whether everything went through. */
    suspend fun syncNow(ctx: Context): Boolean {
        if (!signedIn) return false
        var ok = false
        mutex.withLock {
            withContext(Dispatchers.IO) {
                syncing = true
                try {
                    when (val t = GoogleAuth.token(ctx)) {
                        is TokenResult.Failed -> status = "Offline or blocked: ${t.message}"
                        is TokenResult.NeedsUi -> { signedIn = false; status = "Sign in again to keep syncing" }
                        is TokenResult.Ok -> {
                            if (t.email != null && email == null) email = t.email
                            cycle(DriveApi(t.token))
                            status = "Synced " + Dates.time(System.currentTimeMillis())
                            ok = true
                        }
                    }
                } catch (e: AuthExpired) {
                    status = "Sign-in expired. Tap to sign in again."
                    signedIn = false
                } catch (e: Exception) {
                    status = "Sync failed: ${e.message?.take(80)}"
                } finally {
                    syncing = false
                }
            }
        }
        return ok
    }

    private fun cycle(api: DriveApi, again: Boolean = false) {
        val db = Store.database()
        val keep = appCtx.getSharedPreferences("sync_keep", Context.MODE_PRIVATE)
        var folder = prefs.getString("folder", null)
        if (folder == null) {
            folder = api.folderId()
            // Another folder than last time (it was deleted, or this is another account): send everything to the new one.
            val last = keep.getString("folder", null)
            if (last != null && last != folder) db.forgetRemote()
        }
        prefs.edit().putString("folder", folder).apply()
        keep.edit().putString("folder", folder).apply()
        val remote = try { api.list(folder) } catch (e: java.io.IOException) {
            if (e.message?.contains("404") == true) prefs.edit().remove("folder").apply()
            throw e
        }
        val byName = remote.associateBy { it.name }

        // 0. notes whose files are not there any more. First make sure it is not the folder itself that is gone.
        val before = db.syncRows()
        val gone = before.filter { (id, row) -> row.driveId != null && !row.dirty && byName["$id.md"] == null }
        if (gone.isNotEmpty() && !api.alive(folder)) {
            prefs.edit().remove("folder").apply()
            if (again) throw java.io.IOException("The Notes folder in Drive could not be opened")
            return cycle(api, again = true)
        }
        val synced = before.count { it.value.driveId != null }
        val here = db.allNotes().associateBy { it.id }
        for (id in gone.keys) {
            val n = here[id] ?: continue
            when (planGone(n.trashedAt != null, n.title.isBlank() && n.body.isBlank(), gone.size, synced)) {
                Gone.Delete -> db.deleteLocalOnly(id)
                Gone.Trash -> db.trashLocal(id)
                Gone.Reupload -> db.forgetRemote(listOf(id))
            }
        }

        // 1. deletions made on this device
        val dead = db.tombstones()
        for (driveId in dead) { api.delete(driveId); db.clearTombstone(driveId) }

        // 2. pull
        val copies = ArrayList<Note>()
        val meta = db.syncRows()
        for (rf in remote) {
            if (!rf.name.endsWith(".md")) continue
            val id = rf.name.removeSuffix(".md")
            val row = meta[id]
            // Deleted here a moment ago: its file is in this list, but no longer in Drive.
            if (rf.id in dead || (row == null && before[id] != null)) continue
            if (row != null && row.remoteMod == rf.modified) continue
            val note = NoteFile.parse(id, api.download(rf.id)) ?: continue
            // Asked again now: the note may have been edited while its file was downloading.
            val mine = if (row != null && db.isDirty(id)) db.allNotes().firstOrNull { it.id == id } else null
            when {
                mine == null -> db.saveFromRemote(note, rf.id, rf.modified)
                // The same words on both sides are not a conflict; the newer one's folder, colour and so on win.
                mine.title == note.title && mine.body.trimEnd() == note.body.trimEnd() ->
                    if (note.updatedAt >= mine.updatedAt) db.saveFromRemote(note, rf.id, rf.modified) else db.markRemoteInfo(id, rf.id, rf.modified)
                else -> {
                    // both sides changed: keep this device's version, save the other one as a copy
                    val copy = note.copy(id = UUID.randomUUID().toString(), title = note.title.ifBlank { "Untitled" } + " (other device)")
                    db.saveFromRemote(copy, null, null, dirty = true)
                    copies.add(copy)
                    db.markRemoteInfo(id, rf.id, rf.modified)
                }
            }
        }
        copies.forEach { Store.adopt(it.id, it.body) }
        // 4. push
        val liveNames = HashSet(byName.keys)
        for (n in db.dirtyNotes()) {
            val rowNow = db.syncRows()[n.id]
            if (n.title.isBlank() && n.body.isBlank() && rowNow?.driveId == null) continue
            val existing = byName["${n.id}.md"]
            val saved = if (existing != null) api.update(existing.id, existing.name, NoteFile.format(n))
            else api.create(folder, "${n.id}.md", NoteFile.format(n))
            db.markSynced(n.id, saved.id, saved.modified, n.updatedAt)
            liveNames.add(saved.name)
        }
        // 5. notebooks
        syncNotebooks(api, folder, byName["notebooks.json"])
        syncReminders(api, folder, byName["reminders.json"])
        syncAttachments(api, folder, byName)
        Store.reload()
    }

    /** The full file of a picture or PDF that so far only has its thumbnail on this device. */
    suspend fun fetchFull(a: Attachment): Boolean = withContext(Dispatchers.IO) {
        if (Attach.fullFile(appCtx, a).exists()) return@withContext true
        try {
            val t = GoogleAuth.token(appCtx) as? TokenResult.Ok ?: return@withContext false
            val api = DriveApi(t.token)
            val folder = prefs.getString("folder", null) ?: return@withContext false
            val rf = api.list(folder).firstOrNull { it.name == Attach.remoteFull(a) } ?: return@withContext false
            // Through a temporary file, so a broken download never looks like the real thing.
            val out = Attach.fullFile(appCtx, a)
            val tmp = File(out.path + ".part")
            tmp.writeBytes(api.downloadBytes(rf.id))
            tmp.renameTo(out)
            true
        } catch (e: Exception) { false }
    }

    private fun syncAttachments(api: DriveApi, folder: String, byName: Map<String, DriveApi.RFile>) {
        val db = Store.database()
        val index = byName["attachments.json"]
        val local = db.attachments(true).associateBy { it.id }
        val remoteRows = HashMap<String, Attachment>()
        if (index != null) {
            val arr = JSONArray(api.download(index.id))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                remoteRows[o.getString("id")] = Attachment(
                    o.getString("id"), o.getString("noteId"), o.getString("blob"), o.getString("name"), o.getString("mime"),
                    o.getLong("size"), o.optInt("pages"), o.optInt("w"), o.optInt("h"), o.getString("ext"), o.getLong("updated"),
                    o.optBoolean("deleted"), o.optString("ocr", ""),
                )
            }
        }
        val merged = HashMap<String, Attachment>(local)
        for ((id, r) in remoteRows) {
            val l = merged[id]
            if (l == null || r.updated > l.updated) merged[id] = r
            else if (l.ocr.isEmpty() && r.ocr.isNotEmpty() && r.blob == l.blob) merged[id] = l.copy(ocr = r.ocr)
        }
        for ((id, r) in merged) if (local[id] != r) db.saveAttachment(r)

        val live = merged.values.filter { !it.deleted }
        val sent = HashSet<String>()
        for (a in live) {
            val full = Attach.fullFile(appCtx, a)
            val th = Attach.thumbFile(appCtx, a)
            val fullName = Attach.remoteFull(a)
            val thName = Attach.remoteThumb(a)
            if (full.exists() && byName[fullName] == null && sent.add(fullName)) api.createBytes(folder, fullName, full.readBytes(), a.mime)
            if (th.exists() && byName[thName] == null && sent.add(thName)) api.createBytes(folder, thName, th.readBytes(), "image/jpeg")
            if (!th.exists()) byName[thName]?.let { th.writeBytes(api.downloadBytes(it.id)) }
        }
        // Files nobody refers to any more are removed from Drive and from this device.
        val liveBlobs = live.map { it.blob }.toSet()
        for (a in merged.values.filter { it.deleted && it.blob !in liveBlobs }) {
            byName[Attach.remoteFull(a)]?.let { api.delete(it.id) }
            byName[Attach.remoteThumb(a)]?.let { api.delete(it.id) }
            Attach.fullFile(appCtx, a).delete(); Attach.thumbFile(appCtx, a).delete()
        }
        if (merged != remoteRows) {
            val arr = JSONArray()
            merged.values.sortedBy { it.id }.forEach {
                arr.put(JSONObject().put("id", it.id).put("noteId", it.noteId).put("blob", it.blob).put("name", it.name).put("mime", it.mime)
                    .put("size", it.size).put("pages", it.pages).put("w", it.w).put("h", it.h).put("ext", it.ext)
                    .put("updated", it.updated).put("deleted", it.deleted).put("ocr", it.ocr))
            }
            if (index != null) api.update(index.id, index.name, arr.toString(), "application/json")
            else api.create(folder, "attachments.json", arr.toString(), "application/json")
        }
    }

    /** Reminders travel as one reminders.json; each reminder's newer edit wins, deletions are kept as marks. */
    private fun syncReminders(api: DriveApi, folder: String, file: DriveApi.RFile?) {
        Reminders.init(appCtx)
        val remote = if (file != null) {
            val arr = JSONArray(api.download(file.id))
            (0 until arr.length()).map { Reminder.fromJson(arr.getJSONObject(it)) }
        } else emptyList()
        val merged = Reminders.mergeRemote(remote)
        val remoteById = remote.associateBy { it.id }
        val needsUpload = file == null && merged.isNotEmpty() ||
            merged.size != remote.size || merged.any { m -> remoteById[m.id]?.updated != m.updated }
        if (needsUpload) {
            val arr = JSONArray(); merged.forEach { arr.put(it.toJson()) }
            if (file != null) api.update(file.id, file.name, arr.toString(), "application/json")
            else api.create(folder, "reminders.json", arr.toString(), "application/json")
        }
        Reminders.clearDirty()
    }

    private fun syncNotebooks(api: DriveApi, folder: String, file: DriveApi.RFile?) {
        val db = Store.database()
        val local = db.notebooksAll().associateBy { it.id }
        val remoteRows = HashMap<String, NotesDb.NbRow>()
        if (file != null) {
            val arr = JSONArray(api.download(file.id))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                remoteRows[o.getString("id")] = NotesDb.NbRow(o.getString("id"), o.getString("name"), o.getLong("updated"), o.getBoolean("deleted"), o.optBoolean("locked", false), o.optInt("color", -1))
            }
        }
        val merged = HashMap<String, NotesDb.NbRow>(local)
        for ((id, r) in remoteRows) { val l = merged[id]; if (l == null || r.updated > l.updated) merged[id] = r }
        for ((id, r) in merged) if (local[id] != r) db.saveNotebookRow(r)
        if (merged != remoteRows) {
            val arr = JSONArray()
            merged.values.sortedBy { it.id }.forEach {
                arr.put(JSONObject().put("id", it.id).put("name", it.name).put("updated", it.updated).put("deleted", it.deleted).put("locked", it.locked).put("color", it.color))
            }
            if (file != null) api.update(file.id, file.name, arr.toString(), "application/json")
            else api.create(folder, "notebooks.json", arr.toString(), "application/json")
        }
    }
}
