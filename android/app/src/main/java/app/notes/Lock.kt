package app.notes

/**
 * Locked notes (and notes inside a locked notebook) ask for a fingerprint, face or the phone's PIN, pattern or password
 * before they open. MainActivity supplies the actual prompt.
 */
object Gate {
    var prompt: ((String, () -> Unit) -> Unit)? = null
    var available: () -> Boolean = { false }

    fun isLocked(n: Note): Boolean =
        n.locked || (n.notebookId?.let { id -> Store.notebooks.firstOrNull { it.id == id }?.locked } == true)

    /** Runs [onOk] once the person has unlocked, or straight away when no prompt is wired up. */
    fun require(title: String, onOk: () -> Unit) {
        val p = prompt
        if (p == null) onOk() else p(title, onOk)
    }
}
