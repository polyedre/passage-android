package app.agepass.gen

import java.security.SecureRandom

object PasswordGenerator {
  data class Options(
    val length: Int = 24,
    val lower: Boolean = true,
    val upper: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
  )

  private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
  private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
  private const val DIGITS = "23456789"
  private const val SYMBOLS = "!#\$%&*+-.:;=?@^_~"

  private val random = SecureRandom()

  fun generate(o: Options): String {
    val sets = buildList {
      if (o.lower) add(LOWER)
      if (o.upper) add(UPPER)
      if (o.digits) add(DIGITS)
      if (o.symbols) add(SYMBOLS)
    }.ifEmpty { listOf(LOWER) }
    val length = o.length.coerceIn(sets.size, 128)
    val all = sets.joinToString("")
    while (true) {
      val pw = CharArray(length) { all[random.nextInt(all.length)] }
      // Ensure every selected class is represented.
      if (sets.all { set -> pw.any { it in set } }) return String(pw)
    }
  }
}
