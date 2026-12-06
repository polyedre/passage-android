package app.agepass.store

/**
 * A decrypted entry, in the `pass`/`passage` convention: first line is the
 * password, following lines are free-form (often `key: value`), and an
 * `otpauth://` line holds a TOTP secret.
 */
data class Entry(val content: String) {
  val password: String get() = content.lineSequence().firstOrNull().orEmpty()

  val extraLines: List<String>
    get() = content.lines().drop(1).let { lines -> lines.dropLastWhile { it.isBlank() } }

  val fields: List<Pair<String, String>>
    get() = extraLines.mapNotNull { line ->
      if (line.startsWith("otpauth://")) return@mapNotNull null
      val idx = line.indexOf(':')
      if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
    }

  val notes: List<String>
    get() = extraLines.filter { line ->
      !line.startsWith("otpauth://") && (line.indexOf(':').let { it <= 0 })
    }

  val otpUri: String? get() = extraLines.firstOrNull { it.trim().startsWith("otpauth://") }?.trim()

  val username: String?
    get() = fields.firstOrNull { (k, _) -> k.lowercase() in USERNAME_KEYS }?.second

  companion object {
    private val USERNAME_KEYS = setOf("user", "username", "login", "email", "e-mail")
  }
}
