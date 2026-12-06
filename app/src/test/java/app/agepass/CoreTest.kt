package app.agepass

import app.agepass.age.Age
import app.agepass.age.AgeException
import app.agepass.autofill.AgepassAutofillService
import app.agepass.otp.Totp
import app.agepass.store.Entry
import app.agepass.store.PasswordStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
  private val age = Age(File(System.getProperty("age.bin")), File(System.getProperty("ageKeygen.bin")))

  @Test fun pqRoundTripAndStoreRecipients() {
    val kp = age.generate()
    assertTrue(kp.identity.startsWith("AGE-SECRET-KEY-PQ-1"))
    assertTrue(Age.isPqRecipient(kp.recipient))
    assertEquals(kp.recipient, age.recipientOf(kp.identity))

    val root = Files.createTempDirectory("store").toFile()
    val store = PasswordStore(root, age)
    store.initRecipients(listOf(kp.recipient))
    store.write("web/example.com", "hunter2\nusername: me\n")
    val item = store.all().single()
    assertEquals("web/example.com", item.entryName)
    val e = store.read(item, kp.identity)
    assertEquals("hunter2", e.password)
    assertEquals("me", e.username)

    // Sub-folder recipients take precedence; move re-encrypts.
    val other = age.generate()
    File(root, "team").mkdirs()
    File(root, "team/.age-recipients").writeText("# team\n${other.recipient}\n")
    store.move(item, "team/example.com", kp.identity)
    val moved = store.all().single()
    assertEquals("hunter2", store.read(moved, other.identity).password)
    assertThrows(AgeException::class.java) { store.read(moved, kp.identity) }
    assertTrue(!File(root, "web").exists())
  }

  @Test fun rejectsClassicKeys() {
    val root = Files.createTempDirectory("store").toFile()
    File(root, ".age-recipients").writeText("age1ql3z7hjy54pw3hyww5ayyfg7zqgvc7w3j2elw8zmrj2kg5sfn9aqmcac8p\n")
    assertThrows(AgeException::class.java) { PasswordStore(root, age).write("x", "y") }
    assertThrows(AgeException::class.java) { Age.requirePqIdentity("AGE-SECRET-KEY-1GFPYYSJZGFPYYSJZGFPYYSJZGFPYYSJZGFPYYSJZGFPYYSJZGFPQ4EGAEX") }
  }

  @Test fun entryParsing() {
    val e = Entry("pw\nlogin: bob\nurl: https://x.y\nsome note\notpauth://totp/x?secret=JBSWY3DPEHPK3PXP\n")
    assertEquals("pw", e.password)
    assertEquals("bob", e.username)
    assertEquals(listOf("login" to "bob", "url" to "https://x.y"), e.fields)
    assertEquals(listOf("some note"), e.notes)
    assertEquals("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP", e.otpUri)
  }

  @Test fun totpRfc6238() {
    val secret = "12345678901234567890".toByteArray()
    assertEquals("94287082", Totp(secret, digits = 8).code(59))
    assertEquals("07081804", Totp(secret, digits = 8).code(1111111109))
    val t = Totp.parse("otpauth://totp/Ex:me?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8&issuer=Ex")!!
    assertEquals("94287082", t.code(59))
    assertNull(Totp.parse("otpauth://hotp/x?secret=AA"))
  }

  @Test fun autofillMatching() {
    val entries = listOf("web/github.com", "web/gitlab.com", "mail/proton.me", "bank")
    assertEquals(listOf("web/github.com"), AgepassAutofillService.match(entries, "www.github.com"))
    assertEquals(listOf("web/github.com"), AgepassAutofillService.match(entries, "com.github.android"))
    assertEquals(emptyList<String>(), AgepassAutofillService.match(entries, "com.example.android"))
  }
}
