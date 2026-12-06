package app.agepass.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.agepass.BuildConfig
import app.agepass.gen.PasswordGenerator
import app.agepass.otp.Totp
import app.agepass.store.PasswordStore
import app.agepass.store.StoreItem
import kotlinx.coroutines.delay

@Composable
fun AppRoot(vm: AppViewModel, host: Host) {
  val snackbar = remember { SnackbarHostState() }
  LaunchedEffect(vm.message) {
    vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
  }
  Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
    Box(Modifier.padding(pad).fillMaxSize()) {
      when (vm.gate) {
        Gate.Onboarding -> Onboarding(vm, host)
        Gate.Locked -> Locked(host)
        Gate.StoreSetup -> if (vm.screen is Screen.Clone) CloneScreen(vm) else if (vm.screen is Screen.Settings) SettingsScreen(vm, host) else StoreSetup(vm, host)
        Gate.Ready -> when (val s = vm.screen) {
          Screen.Browser -> Browser(vm)
          is Screen.View -> EntryView(vm, s.item)
          is Screen.Edit -> EditScreen(vm, s)
          Screen.Settings -> SettingsScreen(vm, host)
          Screen.Clone -> CloneScreen(vm)
        }
      }
      vm.busy?.let { label ->
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
          Text(label, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
          LinearProgressIndicator(Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
  TopAppBar(
    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
    actions = { actions() },
    windowInsets = WindowInsets(0), // the root Scaffold already applies system-bar insets
  )
}

// ---- onboarding / lock / setup -------------------------------------------------

@Composable
private fun Onboarding(vm: AppViewModel, host: Host) {
  var paste by rememberSaveable { mutableStateOf(false) }
  var text by remember { mutableStateOf("") }
  Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Spacer(Modifier.height(32.dp))
    Text("agepass", style = MaterialTheme.typography.displaySmall)
    Text("A passage-compatible password store using post-quantum age keys (ML-KEM-768 + X25519).")
    Button({ vm.createIdentity() }, Modifier.fillMaxWidth()) { Text("Create a new key") }
    OutlinedButton({ host.importIdentityFile() }, Modifier.fillMaxWidth()) { Text("Import key from file") }
    OutlinedButton({ paste = !paste }, Modifier.fillMaxWidth()) { Text("Paste key") }
    if (paste) {
      OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("AGE-SECRET-KEY-PQ-1…") },
        visualTransformation = PasswordVisualTransformation(), singleLine = true)
      Button({ vm.importIdentity(text); text = "" }, enabled = text.isNotBlank()) { Text("Import") }
    }
    Text("Only post-quantum identities are supported. Generate one on a computer with `age-keygen` (age ≥ 1.3).",
      style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
private fun Locked(host: Host) {
  LaunchedEffect(Unit) { host.authenticate() }
  Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    Icon(Icons.Filled.Lock, null, Modifier.size(64.dp))
    Spacer(Modifier.height(24.dp))
    Button({ host.authenticate() }) { Text("Unlock") }
  }
}

@Composable
private fun StoreSetup(vm: AppViewModel, host: Host) {
  LaunchedEffect(Unit) { vm.ensureRecipient() }
  Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text("Set up your store", style = MaterialTheme.typography.headlineSmall)
    Text("Store location: ${vm.app.settings.storePath}", style = MaterialTheme.typography.bodySmall)
    Button({ vm.push(Screen.Clone) }, Modifier.fillMaxWidth()) { Text("Clone a git repository") }
    OutlinedButton({ host.pickFolder() }, Modifier.fillMaxWidth()) { Text("Use a folder on this device") }
    OutlinedButton({ vm.createStore() }, Modifier.fillMaxWidth()) { Text("Create a new store here") }
    if (!vm.app.settings.isDefaultStore) TextButton({ vm.useInternalStore() }) { Text("Back to app-private storage") }
    TextButton({ vm.push(Screen.Settings) }) { Text("Settings (key, SSH)") }
    vm.recipient?.let { RecipientCard(vm, it) }
  }
}

@Composable
private fun RecipientCard(vm: AppViewModel, recipient: String) {
  var qr by remember { mutableStateOf(false) }
  Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Your public key", style = MaterialTheme.typography.titleSmall)
      Text(recipient.take(24) + "…" + recipient.takeLast(12), fontFamily = FontFamily.Monospace)
      Row {
        TextButton({ vm.app.copySensitive("Public key", recipient); vm.message = "Public key copied" }) { Text("Copy") }
        TextButton({ qr = !qr }) { Text(if (qr) "Hide QR" else "Show QR") }
      }
      if (qr) QrCode(recipient)
    }
  }
}

// ---- browser ---------------------------------------------------------------------

@Composable
private fun Browser(vm: AppViewModel) {
  var searching by rememberSaveable { mutableStateOf(false) }
  val atRoot = vm.dir.canonicalPath == vm.app.storeDir.canonicalPath
  Scaffold(
    contentWindowInsets = WindowInsets(0),
    topBar = {
      Column {
        Bar(if (atRoot) "agepass" else vm.dir.relativeTo(vm.app.storeDir).path, if (atRoot && vm.query.isEmpty()) null else ({ vm.back() })) {
          IconButton({ searching = !searching; if (!searching) vm.search("") }) { Icon(Icons.Filled.Search, "Search") }
          if (vm.app.git.isRepo) IconButton({ vm.sync() }) { Icon(Icons.Filled.Sync, "Sync") }
          IconButton({ vm.lock() }) { Icon(Icons.Filled.Lock, "Lock") }
          IconButton({ vm.push(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Settings") }
        }
        if (searching) {
          OutlinedTextField(vm.query, vm::search, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text("Search all entries") }, singleLine = true)
        }
      }
    },
    floatingActionButton = {
      FloatingActionButton({ vm.push(Screen.Edit(null, vm.newEntryPrefix(), "")) }) { Icon(Icons.Filled.Add, "New entry") }
    },
  ) { pad ->
    if (vm.items.isEmpty()) {
      Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(if (vm.query.isEmpty()) "No entries yet" else "No match")
      }
    }
    LazyColumn(Modifier.padding(pad).fillMaxSize()) {
      items(vm.items, key = { it.relPath }) { item ->
        ListItem(
          headlineContent = { Text(if (vm.query.isEmpty()) item.name else item.entryName) },
          supportingContent = if (vm.query.isEmpty() && !item.isDir) null else if (item.isDir) ({ Text("folder") }) else null,
          leadingContent = { Icon(if (item.isDir) Icons.Filled.Folder else Icons.Filled.Key, null) },
          modifier = Modifier.clickable { vm.enter(item) },
        )
      }
    }
  }
}

// ---- entry view ----------------------------------------------------------------

@Composable
private fun EntryView(vm: AppViewModel, item: StoreItem) {
  val entry = vm.opened
  var show by remember { mutableStateOf(false) }
  var confirmDelete by remember { mutableStateOf(false) }
  var moving by remember { mutableStateOf(false) }
  Column(Modifier.fillMaxSize()) {
    Bar(item.entryName, { vm.back() }) {
      IconButton({ entry?.let { vm.push(Screen.Edit(item, item.entryName, it.content)) } }) { Icon(Icons.Filled.Edit, "Edit") }
      IconButton({ moving = true }) { Icon(Icons.Filled.Folder, "Move") }
      IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
    }
    if (entry == null) return@Column
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Field("Password", if (show) entry.password else "••••••••••••", mono = true,
        onCopy = { vm.copy("Password", entry.password) }) {
        IconButton({ show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show") }
      }
      entry.otpUri?.let { uri -> Totp.parse(uri)?.let { TotpField(vm, it) } ?: Text("Invalid otpauth URI") }
      entry.fields.forEach { (k, v) -> Field(k, v, onCopy = { vm.copy(k, v) }) }
      if (entry.notes.any { it.isNotBlank() }) {
        HorizontalDivider()
        Text(entry.notes.joinToString("\n"), fontFamily = FontFamily.Monospace)
      }
    }
  }
  if (confirmDelete) {
    AlertDialog(onDismissRequest = { confirmDelete = false },
      title = { Text("Delete ${item.entryName}?") },
      confirmButton = { TextButton({ confirmDelete = false; vm.delete(item) }) { Text("Delete") } },
      dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
  }
  if (moving) {
    var name by remember { mutableStateOf(item.entryName) }
    AlertDialog(onDismissRequest = { moving = false },
      title = { Text("Move / rename") },
      text = { OutlinedTextField(name, { name = it }, singleLine = true) },
      confirmButton = { TextButton({ moving = false; vm.move(item, name) }) { Text("Move") } },
      dismissButton = { TextButton({ moving = false }) { Text("Cancel") } })
  }
}

@Composable
private fun Field(label: String, value: String, mono: Boolean = false, onCopy: () -> Unit, extra: @Composable () -> Unit = {}) {
  Card(Modifier.fillMaxWidth()) {
    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default)
      }
      extra()
      IconButton(onCopy) { Icon(Icons.Filled.ContentCopy, "Copy $label") }
    }
  }
}

@Composable
private fun TotpField(vm: AppViewModel, totp: Totp) {
  var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
  LaunchedEffect(totp) { while (true) { now = System.currentTimeMillis() / 1000; delay(1000) } }
  val code = totp.code(now)
  Field("One-time code (${totp.secondsLeft(now)}s)", code.chunked(3).joinToString(" "), mono = true, onCopy = { vm.copy("Code", code) })
}

// ---- edit ------------------------------------------------------------------------

@Composable
private fun EditScreen(vm: AppViewModel, s: Screen.Edit) {
  val settings = vm.app.settings
  var name by rememberSaveable { mutableStateOf(s.name) }
  var password by rememberSaveable { mutableStateOf(s.content.lineSequence().firstOrNull().orEmpty()) }
  var extra by rememberSaveable { mutableStateOf(s.content.lines().drop(1).joinToString("\n").trimEnd()) }
  var show by remember { mutableStateOf(s.item == null) }
  var length by remember { mutableIntStateOf(settings.genLength) }
  var symbols by remember { mutableStateOf(settings.genSymbols) }
  fun generate() {
    settings.genLength = length; settings.genSymbols = symbols
    password = PasswordGenerator.generate(PasswordGenerator.Options(length = length, symbols = symbols))
    show = true
  }
  Column(Modifier.fillMaxSize()) {
    Bar(if (s.item == null) "New entry" else "Edit", { vm.back() }) {
      TextButton({ vm.save(s.item, name, password + "\n" + (if (extra.isBlank()) "" else extra.trimEnd() + "\n")) },
        enabled = name.isNotBlank() && vm.busy == null) { Text("Save") }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (folder/entry)") }, singleLine = true)
      OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { IconButton({ show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show") } })
      Row(verticalAlignment = Alignment.CenterVertically) {
        Button(::generate) { Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Generate") }
        Spacer(Modifier.width(12.dp))
        TextButton({ length = (length - 4).coerceAtLeast(8) }) { Text("−") }
        Text("$length")
        TextButton({ length = (length + 4).coerceAtMost(64) }) { Text("+") }
        Checkbox(symbols, { symbols = it }); Text("!@#")
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth().height(200.dp),
        label = { Text("Extra (e.g. username: me, otpauth://…)") })
    }
  }
}

// ---- clone -------------------------------------------------------------------------

@Composable
private fun CloneScreen(vm: AppViewModel) {
  var url by rememberSaveable { mutableStateOf("") }
  var user by rememberSaveable { mutableStateOf(vm.app.settings.gitUsername) }
  var pass by remember { mutableStateOf("") }
  val ssh = !url.startsWith("http")
  Column(Modifier.fillMaxSize()) {
    Bar("Clone repository", { vm.back() })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("URL (https://… or git@host:repo)") }, singleLine = true)
      if (ssh) {
        SshKeyCard(vm)
      } else {
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true)
        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Password / token") }, singleLine = true,
          visualTransformation = PasswordVisualTransformation())
      }
      Text("This replaces the content of the app's store folder.", style = MaterialTheme.typography.bodySmall)
      Button({ vm.clone(url, user, pass) }, enabled = url.isNotBlank() && vm.busy == null) { Text("Clone") }
    }
  }
}

@Composable
private fun SshKeyCard(vm: AppViewModel) {
  val pub = vm.app.settings.sshPublicKey
  Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("SSH key", style = MaterialTheme.typography.titleSmall)
      if (pub == null) {
        Text("No SSH key yet.")
      } else {
        Text(pub, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Text("Add this public key to your git host.", style = MaterialTheme.typography.bodySmall)
      }
      Row {
        TextButton({ vm.generateSshKey() }) { Text(if (pub == null) "Generate" else "Regenerate") }
        if (pub != null) TextButton({ vm.app.copySensitive("SSH key", pub); vm.message = "Public key copied" }) { Text("Copy") }
      }
    }
  }
}

// ---- settings ----------------------------------------------------------------------

@Composable
private fun SettingsScreen(vm: AppViewModel, host: Host) {
  val s = vm.app.settings
  var confirmExport by remember { mutableStateOf(false) }
  var confirmForget by remember { mutableStateOf(false) }
  var remote by remember { mutableStateOf(runCatching { vm.app.git.remoteUrl() }.getOrNull().orEmpty()) }
  var user by remember { mutableStateOf(s.gitUsername) }
  var pass by remember { mutableStateOf("") }
  var authorName by remember { mutableStateOf(s.authorName) }
  var authorEmail by remember { mutableStateOf(s.authorEmail) }
  var autoSync by remember { mutableStateOf(s.autoSync) }
  var clip by remember { mutableStateOf(s.clipboardSeconds.toString()) }
  var lockMin by remember { mutableStateOf(s.lockMinutes.toString()) }
  LaunchedEffect(Unit) { vm.ensureRecipient() }

  Column(Modifier.fillMaxSize()) {
    Bar("Settings", {
      s.authorName = authorName; s.authorEmail = authorEmail; s.autoSync = autoSync
      clip.toIntOrNull()?.let { s.clipboardSeconds = it.coerceIn(0, 600) }
      lockMin.toIntOrNull()?.let { s.lockMinutes = it.coerceIn(0, 1440) }
      vm.back()
    })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Section("Key")
      vm.recipient?.let { RecipientCard(vm, it) }
      Row {
        TextButton({ confirmExport = true }) { Text("Export secret key") }
        TextButton({ confirmForget = true }) { Text("Forget key") }
      }

      Section("Store")
      Text(s.storePath, style = MaterialTheme.typography.bodySmall)
      val recipients = remember(vm.items) { vm.rootRecipients() }
      Text("${PasswordStore.RECIPIENTS_FILE}: ${recipients.size} recipient(s)" +
        if (recipients.any { !it.startsWith("age1pq1") }) " — contains non post-quantum keys!" else "",
        style = MaterialTheme.typography.bodySmall)
      Row {
        if (vm.recipient != null && vm.recipient !in recipients) TextButton({ vm.addMeToRecipients() }) { Text("Add my key") }
        TextButton({ vm.reencryptAll() }) { Text("Re-encrypt all") }
      }
      Row {
        TextButton({ host.pickFolder() }) { Text("Use device folder") }
        TextButton({ vm.push(Screen.Clone) }) { Text("Clone") }
        if (!s.isDefaultStore) TextButton({ vm.useInternalStore() }) { Text("App storage") }
      }

      Section("Git")
      OutlinedTextField(remote, { remote = it }, Modifier.fillMaxWidth(), label = { Text("Remote URL") }, singleLine = true)
      OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS username") }, singleLine = true)
      OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS password / token (blank = keep)") },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
      OutlinedTextField(authorName, { authorName = it }, Modifier.fillMaxWidth(), label = { Text("Commit author name") }, singleLine = true)
      OutlinedTextField(authorEmail, { authorEmail = it }, Modifier.fillMaxWidth(), label = { Text("Commit author email") }, singleLine = true)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Push after every change", Modifier.weight(1f)); Switch(autoSync, { autoSync = it })
      }
      Button({ vm.saveGitSettings(remote, user, pass.ifEmpty { null }) }) { Text("Save git settings") }
      SshKeyCard(vm)

      Section("Security")
      OutlinedTextField(clip, { clip = it }, Modifier.fillMaxWidth(), label = { Text("Clear clipboard after (seconds, 0 = never)") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
      OutlinedTextField(lockMin, { lockMin = it }, Modifier.fillMaxWidth(), label = { Text("Lock after (minutes in background)") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
      TextButton({ host.openAutofillSettings() }) { Text("Enable autofill") }

      Section("About")
      Text("agepass ${BuildConfig.VERSION_NAME} · encryption by the official age binary (filippo.io/age)", style = MaterialTheme.typography.bodySmall)
    }
  }
  if (confirmExport) {
    AlertDialog(onDismissRequest = { confirmExport = false },
      title = { Text("Export secret key?") },
      text = { Text("Anyone with this file can decrypt your passwords. Store it somewhere safe.") },
      confirmButton = { TextButton({ confirmExport = false; host.exportIdentity() }) { Text("Export") } },
      dismissButton = { TextButton({ confirmExport = false }) { Text("Cancel") } })
  }
  if (confirmForget) {
    AlertDialog(onDismissRequest = { confirmForget = false },
      title = { Text("Forget key?") },
      text = { Text("The secret key is deleted from this device. Without a backup you lose access to your passwords.") },
      confirmButton = { TextButton({ confirmForget = false; vm.deleteIdentity() }) { Text("Forget") } },
      dismissButton = { TextButton({ confirmForget = false }) { Text("Cancel") } })
  }
}

@Composable
private fun Section(title: String) {
  Spacer(Modifier.height(8.dp))
  Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}
