package app.agepass.age

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AgeException(message: String) : Exception(message)

/**
 * Thin wrapper around the official age CLI (filippo.io/age), which is bundled
 * in the APK. No cryptography is implemented in this app.
 *
 * Only native post-quantum keys (ML-KEM-768 + X25519) are accepted:
 * recipients `age1pq1…`, identities `AGE-SECRET-KEY-PQ-1…`.
 *
 * Secrets never touch the disk: identities are passed on stdin.
 */
class Age(private val ageBin: File, private val keygenBin: File) {

  data class KeyPair(val identity: String, val recipient: String)

  /** Generates a new post-quantum identity (age-keygen defaults to PQ). */
  fun generate(): KeyPair {
    val out = run(listOf(keygenBin.path), stdin = null)
    val identity =
      out.decodeToString().lineSequence().map(String::trim).firstOrNull { it.startsWith(IDENTITY_PREFIX) }
        ?: throw AgeException("age-keygen produced no PQ identity")
    return KeyPair(identity, recipientOf(identity))
  }

  /** Derives the public recipient of a PQ identity. */
  fun recipientOf(identity: String): String {
    val id = requirePqIdentity(identity)
    val out = run(listOf(keygenBin.path, "-y"), stdin = (id + "\n").encodeToByteArray())
    return out.decodeToString().trim().lines().first().also {
      if (!isPqRecipient(it)) throw AgeException("Unexpected recipient: $it")
    }
  }

  /** Decrypts [file] with [identity]. */
  fun decrypt(file: File, identity: String): ByteArray =
    run(listOf(ageBin.path, "--decrypt", "-i", "-", file.path), stdin = (requirePqIdentity(identity) + "\n").encodeToByteArray())

  /** Encrypts [plaintext] to [recipients] and writes it atomically to [out]. */
  fun encrypt(plaintext: ByteArray, recipients: List<String>, out: File) {
    if (recipients.isEmpty()) throw AgeException("No recipients")
    recipients.forEach { if (!isPqRecipient(it)) throw AgeException("Not a post-quantum recipient: $it") }
    out.parentFile?.mkdirs()
    val tmp = File(out.parentFile, ".${out.name}.tmp")
    tmp.delete()
    try {
      val args = buildList {
        add(ageBin.path)
        add("--encrypt")
        recipients.forEach { add("-r"); add(it) }
        add("-o"); add(tmp.path)
      }
      run(args, stdin = plaintext)
      if (!tmp.renameTo(out)) throw AgeException("Could not write ${out.name}")
    } finally {
      tmp.delete()
    }
  }

  private fun run(cmd: List<String>, stdin: ByteArray?): ByteArray {
    val proc = ProcessBuilder(cmd).start()
    val stdout = ByteArrayOutputStream()
    val stderr = ByteArrayOutputStream()
    val tOut = thread { proc.inputStream.copyAll(stdout) }
    val tErr = thread { proc.errorStream.copyAll(stderr) }
    proc.outputStream.use { os -> if (stdin != null) os.write(stdin) }
    if (!proc.waitFor(60, TimeUnit.SECONDS)) {
      proc.destroyForcibly()
      throw AgeException("age timed out")
    }
    tOut.join(); tErr.join()
    if (proc.exitValue() != 0) {
      val msg = stderr.toString().lineSequence().map { it.removePrefix("age: ").removePrefix("error: ").trim() }
        .filter { it.isNotEmpty() && !it.startsWith("[ Did age not do what") && !it.startsWith("[ Report") }
        .firstOrNull() ?: "age failed (${proc.exitValue()})"
      throw AgeException(msg)
    }
    return stdout.toByteArray()
  }

  private fun InputStream.copyAll(out: ByteArrayOutputStream) = use { it.copyTo(out) }

  companion object {
    const val IDENTITY_PREFIX = "AGE-SECRET-KEY-PQ-1"
    const val RECIPIENT_PREFIX = "age1pq1"

    fun isPqRecipient(s: String) = s.startsWith(RECIPIENT_PREFIX) && s.length > 1000

    fun requirePqIdentity(s: String): String {
      val id = s.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
      if (id == null || !id.startsWith(IDENTITY_PREFIX)) {
        throw AgeException("Only post-quantum identities (AGE-SECRET-KEY-PQ-1…) are supported")
      }
      return id
    }
  }
}
