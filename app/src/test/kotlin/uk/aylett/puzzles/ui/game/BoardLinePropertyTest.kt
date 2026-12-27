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
package uk.aylett.puzzles.ui.game

import io.kotest.property.Arb
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BoardLinePropertyTest {
  /** The characters boards are drawn with, so that rules and boxes turn up often. */
  private val boardText =
    Arb
      .list(Arb.element("+---+", "|", " ", "  ", "1", "23", "4567", ".", "#", "-", "\n"), 0..60)

  @Test
  fun `any text is described, with its lines in order`() {
    suspend fun check(text: String) {
      val lines = describeBoard(text)
      val rows = text.trimEnd('\n').lines().size
      val numbers = lines.map { it.number }
      assertEquals(numbers.distinct().sorted(), numbers)
      assertTrue(numbers.all { it in 1..rows })
      assertTrue(lines.all { it.text.isNotBlank() })
    }
    runBlocking {
      checkAll(Arb.string()) { check(it) }
      checkAll(boardText) { check(it.joinToString("")) }
    }
  }

  /** Blanks are counted up, and a listener places the next number by that count. */
  @Test
  fun `a boxed grid accounts for every cell`() {
    val width = 6
    val row = Arb.list(Arb.int(-3, 9), width..width)
    runBlocking {
      checkAll(Arb.list(row, 1..6)) { grid ->
        val rule = "+--".repeat(width) + "+"
        val text =
          grid.joinToString("\n", prefix = "$rule\n", postfix = "\n$rule\n") { cells ->
            cells.joinToString("|", "|", "|") { (if (it > 0) "$it" else "").padEnd(2) }
          }

        val heard =
          describeBoard(text).map { line ->
            line.text.split(", ").flatMap { said ->
              when {
                said == "blank" -> listOf(0)
                said.endsWith(" blanks") -> List(said.substringBefore(' ').toInt()) { 0 }
                else -> listOf(said.toInt())
              }
            }
          }

        assertEquals(grid.map { cells -> cells.map { maxOf(it, 0) } }, heard)
      }
    }
  }
}
