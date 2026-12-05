package fr.galaxie.quarrel

import fr.galaxie.quarrel.ui.components.formatElapsedSince
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun formatElapsedSince_formatsAllScales() {
    val now = 200_000_000_000L
    val minute = 60_000L
    val hour = 3_600_000L
    val day = 86_400_000L

    assertEquals("à l'instant", formatElapsedSince(now - 10_000L, now))
    assertEquals("5 min", formatElapsedSince(now - 5 * minute, now))
    assertEquals("1 h", formatElapsedSince(now - 1 * hour, now))
    assertEquals("1 j", formatElapsedSince(now - 1 * day, now))
    assertEquals("1 sem.", formatElapsedSince(now - 7 * day, now))
    assertEquals("1 mois", formatElapsedSince(now - 31 * day, now))
    assertEquals("1 an", formatElapsedSince(now - 365 * day, now))
    assertEquals("5 ans", formatElapsedSince(now - 5 * 365 * day, now))
  }
}
