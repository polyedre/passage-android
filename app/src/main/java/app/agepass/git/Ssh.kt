package app.agepass.git

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.PublicKey
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.transport.verification.OpenSSHKnownHosts
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteSession
import org.eclipse.jgit.transport.SshSessionFactory
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.util.FS

object SshKeys {
  data class Generated(val privateKeyPem: String, val publicKey: String)

  /** Generates an Ed25519 key in OpenSSH format. */
  fun generateEd25519(comment: String = "agepass"): Generated {
    val gen = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }
    val kp = gen.generateKeyPair()
    val priv = OpenSSHPrivateKeyUtil.encodePrivateKey(kp.private)
    val pub = OpenSSHPublicKeyUtil.encodePublicKey(kp.public)
    val pem = buildString {
      append("-----BEGIN OPENSSH PRIVATE KEY-----\n")
      Base64.getEncoder().encodeToString(priv).chunked(70).forEach { append(it).append('\n') }
      append("-----END OPENSSH PRIVATE KEY-----\n")
    }
    return Generated(pem, "ssh-ed25519 ${Base64.getEncoder().encodeToString(pub)} $comment")
  }
}

/** Trust-on-first-use known_hosts: unknown hosts are recorded, changed keys are rejected. */
private class TofuKnownHosts(file: File) : OpenSSHKnownHosts(file) {
  override fun hostKeyUnverifiableAction(hostname: String, key: PublicKey): Boolean {
    val entry = OpenSSHKnownHosts.HostEntry(null, hostname, KeyType.fromKey(key), key)
    entries().add(entry)
    write(entry)
    return true
  }

  override fun hostKeyChangedAction(hostname: String, key: PublicKey): Boolean = false
}

/** JGit SSH transport backed by sshj, authenticating with the app's private key. */
class SshjSessionFactory(
  private val privateKey: () -> String?,
  private val knownHosts: File,
) : SshSessionFactory() {
  override fun getType(): String = "sshj"

  override fun getSession(uri: URIish, credentialsProvider: CredentialsProvider?, fs: FS?, tms: Int): RemoteSession {
    val key = privateKey() ?: throw IllegalStateException("No SSH key configured. Generate one in Settings → Git.")
    if (!knownHosts.exists()) knownHosts.createNewFile()
    val client = SSHClient(DefaultConfig())
    try {
      client.addHostKeyVerifier(TofuKnownHosts(knownHosts))
      if (tms > 0) {
        client.connectTimeout = tms * 1000
        client.timeout = tms * 1000
      }
      client.connect(uri.host, if (uri.port > 0) uri.port else 22)
      client.authPublickey(uri.user ?: "git", client.loadKeys(key, null, null))
    } catch (e: Exception) {
      client.close()
      throw e
    }
    return SshjSession(client)
  }
}

private class SshjSession(private val client: SSHClient) : RemoteSession {
  override fun exec(commandName: String, timeout: Int): Process {
    val session = client.startSession()
    val cmd = session.exec(commandName)
    return SshjProcess(session, cmd)
  }

  override fun disconnect() = client.close()
}

private class SshjProcess(private val session: Session, private val cmd: Session.Command) : Process() {
  override fun getOutputStream(): OutputStream = cmd.outputStream
  override fun getInputStream(): InputStream = cmd.inputStream
  override fun getErrorStream(): InputStream = cmd.errorStream

  override fun waitFor(): Int {
    cmd.join()
    return exitValue()
  }

  override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
    cmd.join(timeout, unit)
    return !cmd.isOpen
  }

  override fun exitValue(): Int = cmd.exitStatus ?: throw IllegalThreadStateException()

  override fun destroy() {
    runCatching { cmd.close() }
    runCatching { session.close() }
  }
}
