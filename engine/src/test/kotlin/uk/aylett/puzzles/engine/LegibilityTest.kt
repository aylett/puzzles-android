/*
 * Copyright 2026 Andrew Aylett
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package uk.aylett.puzzles.engine

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uk.aylett.puzzles.engine.render.Legibility

class LegibilityTest {
  private val colour = Arb.int(0, 0xFFFFFF).map { it or 0xFF000000.toInt() }

  private fun channel(
    argb: Int,
    shift: Int,
  ) = (argb shr shift) and 0xFF

  @Test
  fun `contrast runs from 1 to 21`() {
    assertEquals(1.0, Legibility.contrast(-1, -1), 0.001)
    assertEquals(21.0, Legibility.contrast(-1, 0xFF000000.toInt()), 0.001)
  }

  @Test
  fun `any colour can be made to stand out from any other`(): Unit =
    runBlocking {
      checkAll(colour, colour) { foreground, background ->
        val out = Legibility.readable(foreground, background)
        if (foreground != background) {
          assertTrue(Legibility.contrast(out, background) >= Legibility.MINIMUM_CONTRAST)
        }
      }
    }

  @Test
  fun `a readable colour is left alone`() {
    assertEquals(0xFF000000.toInt(), Legibility.readable(0xFF000000.toInt(), -1))
  }

  @Test
  fun `an unreadable green stays green`() {
    // Dominosa's second highlight on light paper.
    val out = Legibility.readable(0xFF4DD933.toInt(), ColourScheme.LIGHT_BACKGROUND)
    assertTrue(channel(out, 8) > channel(out, 16) && channel(out, 8) > channel(out, 0))
  }
}
