package app.agepass.autofill

import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import app.agepass.AgepassApp
import app.agepass.BuildConfig
import app.agepass.ui.AgepassTheme
import kotlin.concurrent.thread

/** Unlocks, lets the user pick an entry if needed, decrypts it and returns the filled dataset. */
class AutofillActivity : FragmentActivity() {
  private val app get() = AgepassApp.instance

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // Block screenshots and recents previews (debug builds allow them for development).
    if (!BuildConfig.DEBUG) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    if (!app.vault.exists) { finish(); return }
    if (app.identity != null) proceed() else unlock()
  }

  private fun unlock() {
    if (!app.vault.requiresAuth) { loadIdentity(); return }
    BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
      override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = loadIdentity()
      override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish()
    }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock agepass")
      .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build())
  }

  private fun loadIdentity() {
    runCatching { app.unlock(app.vault.load()) }.onFailure { finish(); return }
    proceed()
  }

  private fun proceed() {
    val entry = intent.getStringExtra(EXTRA_ENTRY)
    if (entry != null) fill(entry) else showPicker()
  }

  private fun showPicker() {
    val all = runCatching { app.store.all().map { it.entryName } }.getOrDefault(emptyList())
    setContent {
      AgepassTheme {
        Surface(Modifier.fillMaxSize()) {
          var q by remember { mutableStateOf(intent.getStringExtra(EXTRA_ORIGIN)?.removePrefix("www.").orEmpty()) }
          val shown = remember(q) {
            val terms = q.lowercase().split(' ').filter { it.isNotEmpty() }
            all.filter { e -> terms.all { e.lowercase().contains(it) } }
          }
          Column {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(16.dp), label = { Text("Search") }, singleLine = true)
            LazyColumn {
              items(shown) { name -> ListItem(headlineContent = { Text(name) }, modifier = Modifier.clickable { fill(name) }) }
            }
          }
        }
      }
    }
  }

  private fun fill(entryName: String) {
    val userId = IntentCompat.getParcelableExtra(intent, EXTRA_USERNAME_ID, AutofillId::class.java)
    val passId = IntentCompat.getParcelableExtra(intent, EXTRA_PASSWORD_ID, AutofillId::class.java)
    val identity = app.identity ?: return finish()
    thread {
      val result = runCatching {
        val store = app.store
        val e = store.read(app.store.all().first { it.entryName == entryName }, identity)
        val pres = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, entryName) }
        @Suppress("DEPRECATION")
        Dataset.Builder(pres).apply {
          if (userId != null) setValue(userId, AutofillValue.forText(e.username ?: entryName.substringAfterLast('/')))
          if (passId != null) setValue(passId, AutofillValue.forText(e.password))
        }.build()
      }
      runOnUiThread {
        result.onSuccess { ds ->
          setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, ds))
        }
        finish()
      }
    }
  }

  companion object {
    const val EXTRA_ENTRY = "entry"
    const val EXTRA_ORIGIN = "origin"
    const val EXTRA_USERNAME_ID = "username_id"
    const val EXTRA_PASSWORD_ID = "password_id"
  }
}
