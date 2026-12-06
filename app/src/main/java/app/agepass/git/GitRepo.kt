package app.agepass.git

import java.io.File
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.TransportCommand
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.SshTransport
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider

/** Credentials for the remote. HTTPS uses username + password/token, SSH uses the app key. */
data class GitAuth(val username: String?, val password: String?, val ssh: SshjSessionFactory)

class GitRepo(private val dir: File) {

  val isRepo: Boolean get() = File(dir, ".git").isDirectory

  private fun open(): Git = Git.open(dir)

  fun remoteUrl(): String? =
    if (!isRepo) null else open().use { it.repository.config.getString("remote", "origin", "url") }

  fun branch(): String? = if (!isRepo) null else open().use { it.repository.branch }

  fun setRemote(url: String) {
    open().use { git ->
      val remotes = git.remoteList().call()
      if (remotes.any { it.name == "origin" }) {
        git.remoteSetUrl().setRemoteName("origin").setRemoteUri(URIish(url)).call()
      } else {
        git.remoteAdd().setName("origin").setUri(URIish(url)).call()
      }
    }
  }

  fun init() {
    dir.mkdirs()
    Git.init().setDirectory(dir).setInitialBranch("main").call().close()
  }

  fun commitAll(message: String, author: PersonIdent) {
    if (!isRepo) return
    open().use { git ->
      git.add().addFilepattern(".").call()
      git.add().addFilepattern(".").setUpdate(true).call() // stage deletions
      if (git.status().call().isClean) return
      git.commit().setMessage(message).setAuthor(author).setCommitter(author).setSign(false).call()
    }
  }

  /** Pull (rebase) then push. Returns a short human-readable summary. */
  fun sync(auth: GitAuth): String {
    open().use { git ->
      val pull = git.pull().setRebase(true).setRemote("origin").configure(auth).call()
      if (!pull.isSuccessful) {
        val status = pull.rebaseResult?.status
        runCatching { git.rebase().setOperation(org.eclipse.jgit.api.RebaseCommand.Operation.ABORT).call() }
        throw IllegalStateException("Pull failed (${status ?: "merge"}). Resolve conflicts on a computer.")
      }
      val results = git.push().setRemote("origin").configure(auth).call()
      val problems = results.flatMap { it.remoteUpdates }
        .filter { it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK &&
          it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE }
      if (problems.isNotEmpty()) throw IllegalStateException("Push rejected: ${problems.joinToString { "${it.remoteName} ${it.status}" }}")
      return "Synced"
    }
  }

  companion object {
    fun clone(url: String, dir: File, auth: GitAuth) {
      if (dir.exists()) dir.deleteRecursively()
      Git.cloneRepository().setURI(url).setDirectory(dir).configure(auth).call().close()
    }

    private fun <C : TransportCommand<C, *>> C.configure(auth: GitAuth): C {
      setTransportConfigCallback { t -> if (t is SshTransport) t.sshSessionFactory = auth.ssh }
      if (!auth.password.isNullOrEmpty()) {
        setCredentialsProvider(UsernamePasswordCredentialsProvider(auth.username.orEmpty(), auth.password))
      }
      setTimeout(30)
      return this
    }
  }
}
