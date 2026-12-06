package app.agepass.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import app.agepass.AgepassApp

/** Fields found in the focused app/page. */
data class Target(val origin: String?, val username: AutofillId?, val password: AutofillId?) {
  val ids: List<AutofillId> get() = listOfNotNull(username, password)
}

class AgepassAutofillService : AutofillService() {

  override fun onFillRequest(request: FillRequest, cancel: CancellationSignal, callback: FillCallback) {
    val structure = request.fillContexts.last().structure
    val target = parse(structure)
    if (target.ids.isEmpty() || structure.activityComponent.packageName == packageName) {
      callback.onSuccess(null)
      return
    }
    val app = AgepassApp.instance
    val matches = runCatching { match(app.store.all().map { it.entryName }, target.origin) }.getOrDefault(emptyList())
    val response = FillResponse.Builder()
    matches.take(5).forEach { name -> response.addDataset(dataset(target, name, name)) }
    response.addDataset(dataset(target, null, if (matches.isEmpty()) "agepass: search…" else "agepass: other…"))
    callback.onSuccess(response.build())
  }

  override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

  private fun dataset(target: Target, entry: String?, label: String): Dataset {
    val pres = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, label) }
    val intent = Intent(this, AutofillActivity::class.java).apply {
      putExtra(AutofillActivity.EXTRA_ENTRY, entry)
      putExtra(AutofillActivity.EXTRA_ORIGIN, target.origin)
      putExtra(AutofillActivity.EXTRA_USERNAME_ID, target.username)
      putExtra(AutofillActivity.EXTRA_PASSWORD_ID, target.password)
    }
    val pi = PendingIntent.getActivity(this, (entry ?: "").hashCode() xor System.nanoTime().toInt(), intent,
      PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE)
    @Suppress("DEPRECATION")
    val b = Dataset.Builder(pres)
    @Suppress("DEPRECATION")
    target.ids.forEach { b.setValue(it, null, pres) }
    b.setAuthentication(pi.intentSender)
    return b.build()
  }

  companion object {
    fun parse(structure: AssistStructure): Target {
      var username: AutofillId? = null
      var password: AutofillId? = null
      var webDomain: String? = null
      var lastText: AutofillId? = null
      fun visit(n: AssistStructure.ViewNode) {
        n.webDomain?.takeIf { it.isNotEmpty() }?.let { webDomain = it }
        val id = n.autofillId
        if (id != null && n.autofillType == View.AUTOFILL_TYPE_TEXT) {
          val hints = n.autofillHints.orEmpty().map { it.lowercase() }
          val html = n.htmlInfo?.attributes?.associate { it.first.lowercase() to it.second.lowercase() }.orEmpty()
          val cls = n.inputType and InputType.TYPE_MASK_VARIATION
          val isPassword = hints.any { "password" in it } || html["type"] == "password" ||
            (n.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (cls == InputType.TYPE_TEXT_VARIATION_PASSWORD || cls == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || cls == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
          val isUser = hints.any { "user" in it || "email" in it || "login" in it } ||
            html["type"] == "email" || html["autocomplete"]?.let { "username" in it || "email" in it } == true ||
            cls == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || cls == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
          when {
            isPassword && password == null -> { password = id; if (username == null) username = lastText }
            isUser && username == null -> username = id
            !isPassword -> lastText = id
          }
        }
        for (i in 0 until n.childCount) visit(n.getChildAt(i))
      }
      for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode)
      val origin = webDomain ?: structure.activityComponent.packageName
      return Target(origin, username, password)
    }

    /** Entries whose path contains the domain (or the app's distinctive package segment). */
    fun match(entries: List<String>, origin: String?): List<String> {
      if (origin == null) return emptyList()
      val o = origin.lowercase().removePrefix("www.")
      val isDomain = '.' in o && !o.startsWith("com.") && !o.startsWith("org.")
      val terms = if (isDomain) {
        listOf(o, o.split('.').dropLast(1).lastOrNull().orEmpty()).filter { it.length >= 3 }
      } else {
        o.split('.').filter { it !in setOf("com", "org", "net", "android", "app", "apps", "mobile") && it.length >= 3 }
      }
      return entries.filter { e -> val l = e.lowercase(); terms.any { l.contains(it) } }
        .sortedBy { e -> if (e.lowercase().contains(o)) 0 else 1 }
    }
  }
}
