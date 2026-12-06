package app.agepass

import android.content.Context
import java.io.File

/** Plain (non-secret) preferences. */
class Settings(context: Context) {
  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  private val defaultStore = File(context.filesDir, "store").path

  /** Absolute path of the store. Defaults to app-private storage. */
  var storePath: String
    get() = prefs.getString("store_path", null) ?: defaultStore
    set(v) = prefs.edit().putString("store_path", v).apply()

  val isDefaultStore: Boolean get() = storePath == defaultStore

  var gitUsername: String
    get() = prefs.getString("git_username", "").orEmpty()
    set(v) = prefs.edit().putString("git_username", v).apply()

  var authorName: String
    get() = prefs.getString("author_name", "agepass").orEmpty()
    set(v) = prefs.edit().putString("author_name", v).apply()

  var authorEmail: String
    get() = prefs.getString("author_email", "agepass@localhost").orEmpty()
    set(v) = prefs.edit().putString("author_email", v).apply()

  var autoSync: Boolean
    get() = prefs.getBoolean("auto_sync", false)
    set(v) = prefs.edit().putBoolean("auto_sync", v).apply()

  var clipboardSeconds: Int
    get() = prefs.getInt("clipboard_seconds", 45)
    set(v) = prefs.edit().putInt("clipboard_seconds", v).apply()

  var lockMinutes: Int
    get() = prefs.getInt("lock_minutes", 5)
    set(v) = prefs.edit().putInt("lock_minutes", v).apply()

  var genLength: Int
    get() = prefs.getInt("gen_length", 24)
    set(v) = prefs.edit().putInt("gen_length", v).apply()

  var genSymbols: Boolean
    get() = prefs.getBoolean("gen_symbols", true)
    set(v) = prefs.edit().putBoolean("gen_symbols", v).apply()

  var sshPublicKey: String?
    get() = prefs.getString("ssh_public_key", null)
    set(v) = prefs.edit().putString("ssh_public_key", v).apply()
}
