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
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.float
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.pair
import io.kotest.property.arbitrary.triple
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uk.aylett.puzzles.engine.PointerAction
import uk.aylett.puzzles.engine.PointerButton

/**
 * Some back ends assert that presses and releases arrive in order, and an assert takes the engine
 * with it, so whatever the pointer does the mid-end must see one well-formed click or nothing.
 */
class GestureTranslatorPropertyTest {
  private enum class Event { MOVE, LONG_PRESS, UP, CANCEL }

  private val position = Arb.pair(Arb.float(-500f, 500f), Arb.float(-500f, 500f))
  private val events = Arb.list(Arb.pair(Arb.element(Event.entries), position), 0..30)

  @Test
  fun `any run of pointer events presses at most one button and always lets it go`() {
    runBlocking {
      checkAll(Arb.triple(position, events, Arb.boolean())) { (start, then, swap) ->
        val sent = mutableListOf<Pair<PointerAction, PointerButton>>()
        val translator =
          GestureTranslator(8f, swap) { action, button, _, _ ->
            sent += action to button
          }
        translator.down(start.first, start.second)
        for ((event, at) in then) {
          val (x, y) = at
          when (event) {
            Event.MOVE -> translator.move(x, y)
            Event.LONG_PRESS -> translator.longPressElapsed()
            Event.UP -> translator.up(x, y)
            Event.CANCEL -> translator.cancel(x, y)
          }
        }
        // As the canvas does: every gesture ends one way or the other.
        translator.cancel(start.first, start.second)

        if (sent.isNotEmpty()) {
          assertEquals(PointerAction.DOWN, sent.first().first)
          assertEquals(PointerAction.UP, sent.last().first)
          assertEquals(1, sent.map { it.second }.distinct().size)
          sent.subList(1, sent.lastIndex).forEach { assertEquals(PointerAction.DRAG, it.first) }
        } else {
          // Only a gesture taken away before it became anything sends nothing.
          val outcome = then.firstOrNull { it.first != Event.MOVE }?.first
          assertTrue(outcome == null || outcome == Event.CANCEL)
        }
        assertFalse(translator.isUndecided)
      }
    }
  }
}
