package app.agepass.store

import app.agepass.age.Age
import app.agepass.age.AgeException
import java.io.File

/** A node in the store: either a folder or an `.age` entry. */
data class StoreItem(val file: File, val relPath: String, val isDir: Boolean) {
  val name: String get() = if (isDir) file.name else file.name.removeSuffix(EXT)

  /** Path without extension, as `passage` shows it (e.g. `web/github.com`). */
  val entryName: String get() = relPath.removeSuffix(EXT)

  companion object {
    const val EXT = ".age"
  }
}

/**
 * A `passage`-compatible store: a directory tree of `*.age` files, where the
 * recipients of each file come from the nearest `.age-recipients` file up the
 * tree (stopping at the store root).
 */
class PasswordStore(val root: File, private val age: Age) {

  fun list(dir: File = root): List<StoreItem> =
    (dir.listFiles() ?: emptyArray())
      .filter { !it.name.startsWith(".") }
      .filter { it.isDirectory || it.name.endsWith(StoreItem.EXT) }
      .map { StoreItem(it, it.relativeTo(root).path, it.isDirectory) }
      .sortedWith(compareBy<StoreItem>({ !it.isDir }, { it.name.lowercase() }))

  fun all(): List<StoreItem> =
    root.walkTopDown()
      .onEnter { it == root || !it.name.startsWith(".") }
      .filter { it.isFile && it.name.endsWith(StoreItem.EXT) }
      .map { StoreItem(it, it.relativeTo(root).path, false) }
      .sortedBy { it.relPath.lowercase() }
      .toList()

  /** Fuzzy-ish search: every whitespace-separated term must appear in the path. */
  fun search(query: String): List<StoreItem> {
    val terms = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (terms.isEmpty()) return emptyList()
    return all().filter { item -> terms.all { item.entryName.lowercase().contains(it) } }
  }

  fun recipientsFileFor(target: File): File? {
    var dir: File? = if (target.isDirectory) target else target.parentFile
    while (dir != null) {
      val f = File(dir, RECIPIENTS_FILE)
      if (f.isFile) return f
      if (dir.canonicalPath == root.canonicalPath) break
      dir = dir.parentFile
    }
    return null
  }

  fun recipientsFor(target: File): List<String> {
    val f = recipientsFileFor(target) ?: throw AgeException("No $RECIPIENTS_FILE found in the store")
    val recipients = parseRecipients(f.readText())
    if (recipients.isEmpty()) throw AgeException("${f.relativeTo(root).path} lists no recipients")
    val nonPq = recipients.filterNot(Age::isPqRecipient)
    if (nonPq.isNotEmpty()) {
      throw AgeException("${f.relativeTo(root).path} contains non post-quantum recipients: ${nonPq.joinToString { it.take(16) + "…" }}")
    }
    return recipients
  }

  fun read(item: StoreItem, identity: String): Entry = Entry(age.decrypt(item.file, identity).decodeToString())

  fun fileFor(entryName: String): File {
    val clean = entryName.trim().trim('/').removeSuffix(StoreItem.EXT)
    require(clean.isNotEmpty() && clean.split('/').none { it == ".." || it == "." || it.isEmpty() }) { "Invalid name" }
    return File(root, clean + StoreItem.EXT)
  }

  fun write(entryName: String, content: String): File {
    val file = fileFor(entryName)
    age.encrypt(content.encodeToByteArray(), recipientsFor(file), file)
    return file
  }

  /** Moves an entry, re-encrypting it if the destination uses other recipients. */
  fun move(item: StoreItem, newName: String, identity: String): File {
    val dest = fileFor(newName)
    if (dest.exists()) throw AgeException("${dest.relativeTo(root).path} already exists")
    dest.parentFile?.mkdirs()
    val same = recipientsFor(item.file).sorted() == recipientsFor(dest).sorted()
    if (same) {
      if (!item.file.renameTo(dest)) throw AgeException("Rename failed")
    } else {
      val plain = age.decrypt(item.file, identity)
      age.encrypt(plain, recipientsFor(dest), dest)
      item.file.delete()
    }
    pruneEmptyDirs(item.file.parentFile)
    return dest
  }

  fun delete(item: StoreItem) {
    if (item.isDir) item.file.deleteRecursively() else item.file.delete()
    pruneEmptyDirs(item.file.parentFile)
  }

  /** Creates a new store root with a `.age-recipients` file. */
  fun initRecipients(recipients: List<String>) {
    root.mkdirs()
    File(root, RECIPIENTS_FILE).writeText(recipients.joinToString("\n", postfix = "\n"))
  }

  private fun pruneEmptyDirs(start: File?) {
    var dir = start
    while (dir != null && dir.canonicalPath != root.canonicalPath && dir.list()?.isEmpty() == true) {
      dir.delete()
      dir = dir.parentFile
    }
  }

  companion object {
    const val RECIPIENTS_FILE = ".age-recipients"

    fun parseRecipients(text: String): List<String> =
      text.lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.toList()
  }
}
