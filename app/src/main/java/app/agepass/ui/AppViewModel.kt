package app.agepass.ui

import android.security.keystore.UserNotAuthenticatedException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.agepass.AgepassApp
import app.agepass.age.Age
import app.agepass.git.GitRepo
import app.agepass.git.SshKeys
import app.agepass.store.Entry
import app.agepass.store.PasswordStore
import app.agepass.store.StoreItem
import app.agepass.vault.SecretBox
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
  data object Browser : Screen
  data class View(val item: StoreItem) : Screen
  data class Edit(val item: StoreItem?, val name: String, val content: String) : Screen
  data object Settings : Screen
  data object Clone : Screen
}

enum class Gate { Onboarding, Locked, StoreSetup, Ready }

class AppViewModel : ViewModel() {
  val app = AgepassApp.instance

  var gate by mutableStateOf(Gate.Onboarding)
    private set
  val stack = mutableStateListOf<Screen>(Screen.Browser)
  var dir by mutableStateOf(app.storeDir)
    private set
  var items by mutableStateOf<List<StoreItem>>(emptyList())
    private set
  var query by mutableStateOf("")
    private set
  var busy by mutableStateOf<String?>(null)
    private set
  var message by mutableStateOf<String?>(null)
  var recipient by mutableStateOf<String?>(null)
    private set
  /** Decrypted content of the entry currently shown. */
  var opened by mutableStateOf<Entry?>(null)
    private set

  /** Set by the Activity: shows the unlock prompt and calls back on success. */
  var authenticator: ((onSuccess: () -> Unit) -> Unit)? = null

  init {
    refreshGate()
  }

  val screen: Screen get() = stack.last()

  fun refreshGate() {
    gate = when {
      !app.vault.exists -> Gate.Onboarding
      app.identity == null -> Gate.Locked
      !storeLooksValid() -> Gate.StoreSetup
      else -> Gate.Ready
    }
    if (gate != Gate.Ready) {
      stack.clear(); stack.add(Screen.Browser)
      opened = null
    }
    if (gate == Gate.Ready || gate == Gate.StoreSetup) {
      if (!dir.path.startsWith(app.storeDir.path)) dir = app.storeDir
      refreshList()
    }
  }

  private fun storeLooksValid(): Boolean {
    val root = app.storeDir
    return root.isDirectory && (File(root, PasswordStore.RECIPIENTS_FILE).exists() || File(root, ".git").exists())
  }

  // ---- navigation ------------------------------------------------------------

  fun push(s: Screen) { stack.add(s) }

  /** Returns false when there is nothing to go back to. */
  fun back(): Boolean {
    if (stack.size > 1) {
      val leaving = stack.removeAt(stack.lastIndex)
      if (leaving is Screen.View) opened = null
      if (screen is Screen.View && opened == null) open((screen as Screen.View).item, push = false)
      return true
    }
    if (query.isNotEmpty()) { search(""); return true }
    if (dir.canonicalPath != app.storeDir.canonicalPath) { dir = dir.parentFile!!; refreshList(); return true }
    return false
  }

  fun enter(item: StoreItem) {
    if (item.isDir) { dir = item.file; query = ""; refreshList() } else open(item)
  }

  fun search(q: String) { query = q; refreshList() }

  fun refreshList() {
    val store = app.store
    items = if (query.isBlank()) store.list(dir) else store.search(query)
  }

  // ---- identity --------------------------------------------------------------

  fun createIdentity() = work("Generating post-quantum key…") {
    val kp = app.age.generate()
    persistIdentity(kp.identity, kp.recipient)
  }

  fun importIdentity(text: String) = work("Importing key…") {
    val id = Age.requirePqIdentity(text)
    val r = app.age.recipientOf(id) // validates the key
    persistIdentity(id, r)
  }

  /** Saves the identity in the vault, asking for biometric / device credential if the new key needs it. */
  private suspend fun persistIdentity(id: String, r: String) {
    try {
      app.vault.save(id)
    } catch (e: UserNotAuthenticatedException) {
      val auth = authenticator ?: throw e
      withContext(Dispatchers.Main) {
        auth {
          work("Saving key…") {
            app.vault.save(id, newKey = false)
            app.unlock(id)
            recipient = r
          }
        }
      }
      return
    }
    app.unlock(id)
    recipient = r
  }

  /** Called after a successful BiometricPrompt (or directly if no auth is needed). */
  fun unlock() = work(null) {
    val id = app.vault.load()
    app.unlock(id)
    recipient = app.age.recipientOf(id)
  }

  fun lock() { app.lock(); refreshGate() }

  fun deleteIdentity() { app.lock(); app.vault.delete(); recipient = null; refreshGate() }

  fun ensureRecipient() {
    if (recipient == null && app.identity != null) work(null) { recipient = app.age.recipientOf(app.identity!!) }
  }

  // ---- store setup -----------------------------------------------------------

  fun createStore() = work("Creating store…") {
    val r = recipient ?: app.age.recipientOf(app.identity!!)
    app.store.initRecipients(listOf(r))
    val repo = app.git
    if (!repo.isRepo) repo.init()
    repo.commitAll("Initialize store", app.author())
  }

  fun useFolder(path: String) = work("Opening folder…") {
    val f = File(path)
    if (!f.isDirectory) throw IllegalArgumentException("Not a folder: $path")
    app.settings.storePath = f.path
    dir = f
  }

  fun useInternalStore() = work(null) {
    app.settings.storePath = File(app.filesDir, "store").path
    dir = app.storeDir
  }

  fun clone(url: String, username: String, password: String) = work("Cloning…") {
    app.settings.gitUsername = username
    app.secrets.put(SecretBox.GIT_PASSWORD, password.ifEmpty { null })
    val target = if (app.settings.isDefaultStore) app.storeDir else File(app.filesDir, "store").also { app.settings.storePath = it.path }
    GitRepo.clone(url.trim(), target, app.gitAuth())
    dir = target
    withContext(Dispatchers.Main) { stack.clear(); stack.add(Screen.Browser) }
  }

  fun generateSshKey() = work("Generating SSH key…") {
    val k = SshKeys.generateEd25519()
    app.secrets.put(SecretBox.SSH_PRIVATE_KEY, k.privateKeyPem)
    app.settings.sshPublicKey = k.publicKey
  }

  fun saveGitSettings(url: String, username: String, password: String?) = work(null) {
    val repo = app.git
    if (!repo.isRepo) repo.init()
    if (url.isNotBlank()) repo.setRemote(url.trim())
    app.settings.gitUsername = username
    if (password != null) app.secrets.put(SecretBox.GIT_PASSWORD, password.ifEmpty { null })
    message = "Git settings saved"
  }

  fun sync() = work("Syncing…") {
    val repo = app.git
    if (!repo.isRepo || repo.remoteUrl() == null) throw IllegalStateException("No git remote configured (Settings → Git)")
    repo.commitAll("Sync from agepass", app.author())
    message = repo.sync(app.gitAuth())
  }

  /** Re-encrypts every entry to the recipients currently configured for it. */
  fun reencryptAll() = work("Re-encrypting…") {
    val store = app.store
    val id = app.identity!!
    var n = 0
    for (item in store.all()) {
      val plain = store.read(item, id).content
      store.write(item.entryName, plain)
      n++
    }
    message = "Re-encrypted $n entries" + (app.commit("Re-encrypt store")?.let { " (git: $it)" } ?: "")
  }

  fun addMeToRecipients() = work(null) {
    val f = File(app.storeDir, PasswordStore.RECIPIENTS_FILE)
    val r = recipient ?: app.age.recipientOf(app.identity!!)
    val existing = if (f.exists()) PasswordStore.parseRecipients(f.readText()) else emptyList()
    if (r !in existing) f.appendText((if (f.exists() && !f.readText().endsWith("\n") && f.length() > 0) "\n" else "") + r + "\n")
    message = "Added your key to ${PasswordStore.RECIPIENTS_FILE}" + (app.commit("Add recipient")?.let { " (git: $it)" } ?: "")
  }

  fun rootRecipients(): List<String> =
    File(app.storeDir, PasswordStore.RECIPIENTS_FILE).takeIf { it.exists() }?.let { PasswordStore.parseRecipients(it.readText()) }.orEmpty()

  // ---- entries ---------------------------------------------------------------

  fun open(item: StoreItem, push: Boolean = true) = work("Decrypting…") {
    val e = app.store.read(item, app.identity ?: throw IllegalStateException("Locked"))
    withContext(Dispatchers.Main) {
      opened = e
      if (push) stack.add(Screen.View(item))
    }
  }

  fun save(original: StoreItem?, name: String, content: String) = work("Encrypting…") {
    val store = app.store
    val target = store.fileFor(name)
    if (original == null && target.exists()) throw IllegalArgumentException("$name already exists")
    if (original != null && original.file.canonicalPath != target.canonicalPath) {
      if (target.exists()) throw IllegalArgumentException("$name already exists")
      store.write(name, content)
      original.file.delete()
    } else {
      store.write(name, content)
    }
    val item = StoreItem(target, target.relativeTo(app.storeDir).path, false)
    val gitErr = app.commit(if (original == null) "Add ${item.entryName}" else "Edit ${item.entryName}")
    withContext(Dispatchers.Main) {
      stack.removeAt(stack.lastIndex) // edit
      if (stack.lastOrNull() is Screen.View) stack.removeAt(stack.lastIndex)
      opened = Entry(content)
      stack.add(Screen.View(item))
      if (gitErr != null) message = "Saved, but git failed: $gitErr"
    }
  }

  fun move(item: StoreItem, newName: String) = work("Moving…") {
    val dest = app.store.move(item, newName, app.identity!!)
    val newItem = StoreItem(dest, dest.relativeTo(app.storeDir).path, false)
    val gitErr = app.commit("Move ${item.entryName} to ${newItem.entryName}")
    withContext(Dispatchers.Main) {
      stack[stack.lastIndex] = Screen.View(newItem)
      gitErr?.let { message = "Moved, but git failed: $it" }
    }
  }

  fun delete(item: StoreItem) = work(null) {
    app.store.delete(item)
    val gitErr = app.commit("Remove ${item.entryName}")
    withContext(Dispatchers.Main) {
      if (screen is Screen.View) { stack.removeAt(stack.lastIndex); opened = null }
      message = "Deleted ${item.entryName}" + (gitErr?.let { " (git: $it)" } ?: "")
    }
  }

  fun copy(label: String, text: String) {
    app.copySensitive(label, text)
    message = "$label copied (cleared in ${app.settings.clipboardSeconds}s)"
  }

  /** Name prefix for new entries created from the current folder. */
  fun newEntryPrefix(): String {
    val rel = dir.relativeTo(app.storeDir).path
    return if (rel.isEmpty()) "" else "$rel/"
  }

  private fun work(label: String?, block: suspend () -> Unit) {
    viewModelScope.launch {
      busy = label ?: busy
      try {
        withContext(Dispatchers.IO) { block() }
      } catch (e: Exception) {
        message = e.message ?: e.toString()
      } finally {
        busy = null
        refreshGate()
      }
    }
  }
}
