package app.agepass

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import app.agepass.age.Age
import app.agepass.git.GitAuth
import app.agepass.git.GitRepo
import app.agepass.git.SshjSessionFactory
import app.agepass.store.PasswordStore
import app.agepass.vault.IdentityVault
import app.agepass.vault.SecretBox
import java.io.File
import java.security.Security
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.eclipse.jgit.lib.PersonIdent

class AgepassApp : Application() {
  lateinit var settings: Settings
  lateinit var secrets: SecretBox
  lateinit var vault: IdentityVault
  lateinit var age: Age

  /** The decrypted identity, held in memory only while unlocked. */
  @Volatile var identity: String? = null
    private set
  private var backgroundedAt = 0L

  private val handler = Handler(Looper.getMainLooper())

  override fun onCreate() {
    super.onCreate()
    instance = this
    // Android ships a stripped-down "BC" provider; sshj needs the full one.
    Security.removeProvider("BC")
    Security.addProvider(BouncyCastleProvider())
    // JGit looks for ~/.gitconfig.
    System.setProperty("user.home", filesDir.path)

    settings = Settings(this)
    secrets = SecretBox(this)
    vault = IdentityVault(this)
    val libDir = File(applicationInfo.nativeLibraryDir)
    age = Age(File(libDir, "libage.so"), File(libDir, "libage_keygen.so"))
  }

  val storeDir: File get() = File(settings.storePath)
  val store: PasswordStore get() = PasswordStore(storeDir, age)
  val git: GitRepo get() = GitRepo(storeDir)

  fun gitAuth() = GitAuth(
    username = settings.gitUsername.ifEmpty { null },
    password = secrets.get(SecretBox.GIT_PASSWORD),
    ssh = SshjSessionFactory({ secrets.get(SecretBox.SSH_PRIVATE_KEY) }, File(filesDir, "known_hosts")),
  )

  fun author() = PersonIdent(settings.authorName, settings.authorEmail)

  /** Commit (if the store is a git repo) and optionally push. Returns an error message, if any. */
  fun commit(message: String): String? = runCatching {
    val repo = git
    if (!repo.isRepo) return null
    repo.commitAll(message, author())
    if (settings.autoSync && repo.remoteUrl() != null) repo.sync(gitAuth())
    null
  }.getOrElse { it.message ?: it.toString() }

  fun unlock(identity: String) {
    this.identity = identity
    backgroundedAt = 0
  }

  fun lock() {
    identity = null
  }

  fun onBackground() {
    backgroundedAt = SystemClock.elapsedRealtime()
  }

  /** Locks if the app stayed in background longer than the configured timeout. */
  fun onForeground() {
    val mins = settings.lockMinutes
    if (backgroundedAt != 0L && SystemClock.elapsedRealtime() - backgroundedAt > mins * 60_000L) lock()
    backgroundedAt = 0
  }

  fun copySensitive(label: String, text: String) {
    val cm = getSystemService(ClipboardManager::class.java)
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    cm.setPrimaryClip(clip)
    val seconds = settings.clipboardSeconds
    if (seconds > 0) {
      handler.removeCallbacksAndMessages(CLIP_TOKEN)
      handler.postAtTime({
        val current = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (current == null || current == text) cm.clearPrimaryClip()
      }, CLIP_TOKEN, SystemClock.uptimeMillis() + seconds * 1000L)
    }
  }

  companion object {
    lateinit var instance: AgepassApp
      private set
    private val CLIP_TOKEN = Any()
  }
}
