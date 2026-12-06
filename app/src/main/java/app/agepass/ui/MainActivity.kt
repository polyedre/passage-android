package app.agepass.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings as AndroidSettings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.agepass.AgepassApp
import app.agepass.BuildConfig

/** Things the UI asks the Activity to do (system pickers, prompts). */
interface Host {
  fun authenticate()
  fun importIdentityFile()
  fun exportIdentity()
  fun pickFolder()
  fun openAutofillSettings()
}

class MainActivity : FragmentActivity(), Host {
  private val vm: AppViewModel by viewModels()
  private val app get() = AgepassApp.instance

  private val openIdentity =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri ?: return@registerForActivityResult
      val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }.orEmpty()
      vm.importIdentity(text)
    }

  private val createExport =
    registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
      val id = app.identity
      if (uri != null && id != null) {
        contentResolver.openOutputStream(uri)?.use { it.write((id + "\n").toByteArray()) }
        vm.message = "Identity exported"
      }
    }

  private val openTree =
    registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      uri ?: return@registerForActivityResult
      val path = treeUriToPath(uri)
      if (path == null) vm.message = "Pick a folder on the device's main storage" else vm.useFolder(path)
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // Block screenshots and recents previews (debug builds allow them for development).
    if (!BuildConfig.DEBUG) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    vm.authenticator = ::prompt
    setContent {
      AgepassTheme {
        BackHandler(enabled = true) { if (!vm.back()) finish() }
        AppRoot(vm, this)
      }
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    if (isFinishing) vm.authenticator = null
  }

  override fun onStart() {
    super.onStart()
    app.onForeground()
    vm.refreshGate()
  }

  override fun onStop() {
    super.onStop()
    app.onBackground()
  }

  override fun authenticate() {
    if (!app.vault.requiresAuth) vm.unlock() else prompt { vm.unlock() }
  }

  /** Biometric or device-credential prompt; unlocks time-bound Keystore keys for a few seconds. */
  private fun prompt(onSuccess: () -> Unit) {
    val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
          if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_CANCELED) vm.message = errString.toString()
        }
      })
    prompt.authenticate(
      BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock agepass")
        .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        .build()
    )
  }

  override fun importIdentityFile() = openIdentity.launch(arrayOf("*/*"))

  override fun exportIdentity() = createExport.launch("agepass-identity.txt")

  override fun pickFolder() {
    if (!Environment.isExternalStorageManager()) {
      vm.message = "Allow \"All files access\" to use a folder on the device, then pick it again"
      startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
      return
    }
    openTree.launch(null)
  }

  override fun openAutofillSettings() {
    startActivity(Intent(AndroidSettings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:$packageName")))
  }

  /** Converts a SAF tree URI on primary storage into a file path. */
  private fun treeUriToPath(uri: Uri): String? {
    val docId = DocumentsContract.getTreeDocumentId(uri)
    val (volume, rel) = docId.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    if (volume != "primary") return null
    return Environment.getExternalStorageDirectory().path + (if (rel.isEmpty()) "" else "/$rel")
  }
}
