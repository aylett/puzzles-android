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

import io.kotest.assertions.withClue
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

/**
 * Plays every puzzle at random, much as a child with the phone might, then saves and restores it.
 * Anything the app can send must leave the engine standing, and whatever state it reaches must
 * survive being put away. Drawing is left to [DrawingSink]'s no-ops, so this says nothing of pixels.
 */
class RandomPlayTest {
  /** Positions are in thousandths of the drawn size, running a little off every edge. */
  private data class Point(
    val x: Int,
    val y: Int,
  )

  private sealed interface Input {
    data class Gesture(
      val button: PointerButton,
      val down: Point,
      val drags: List<Point>,
      val stylus: Boolean,
    ) : Input

    data class Key(
      val code: Int,
    ) : Input
  }

  private val point =
    Arb.int(-50, 1050).let { axis -> Arb.list(axis, 2..2).map { (x, y) -> Point(x, y) } }

  private val gesture =
    Arb
      .list(point, 1..6)
      .let { points ->
        Arb.choice(
          points.map { PointerButton.LEFT to it },
          points.map { PointerButton.RIGHT to it },
          points.map { PointerButton.MIDDLE to it },
        )
      }.let { pressed ->
        Arb.choice(
          pressed.map { (button, path) -> Input.Gesture(button, path[0], path.drop(1), false) },
          pressed.map { (button, path) -> Input.Gesture(button, path[0], path.drop(1), true) },
        )
      }

  /** A short straight drag, which is what a move is in Pegs, Bridges and their like. */
  private val hop =
    Arb.bind(point, Arb.int(80, 450), Arb.element(0, 1, 2, 3)) { from, length, way ->
      val to =
        when (way) {
          0 -> from.copy(x = from.x + length)
          1 -> from.copy(x = from.x - length)
          2 -> from.copy(y = from.y + length)
          else -> from.copy(y = from.y - length)
        }
      Input.Gesture(PointerButton.LEFT, from, listOf(to), false)
    }

  private val key =
    Arb
      .element(
        listOf(
          Buttons.CURSOR_UP,
          Buttons.CURSOR_DOWN,
          Buttons.CURSOR_LEFT,
          Buttons.CURSOR_RIGHT,
        ).flatMap { listOf(it, it or Buttons.MOD_SHFT, it or Buttons.MOD_CTRL) } +
          listOf(Buttons.CURSOR_SELECT, Buttons.CURSOR_SELECT2, '\b'.code) +
          listOf(Buttons.UI_UNDO, Buttons.UI_REDO, Buttons.UI_SOLVE) +
          "0123456789".map { it.code or Buttons.MOD_NUM_KEYPAD } +
          // Digits and letters are what games take; `n` is left out as it starts another game.
          "0123456789abcdefghijklmopqrstuvwxyzMHG ".map { it.code },
      ).map { Input.Key(it) }

  private val inputs = Arb.list(Arb.choice(gesture, gesture, hop, key), 0..40)

  private fun open(): WasmMidend {
    val hooks = EngineHooks()
    var blitters = 0
    hooks.drawingSink = NullSink { ++blitters }
    return PuzzleEngine.instantiate(hooks)
  }

  private fun WasmMidend.play(
    me: Int,
    input: Input,
    size: Pair<Int, Int>,
  ) {
    when (input) {
      is Input.Key -> {
        processKey(me, 0, 0, input.code)
      }

      is Input.Gesture -> {
        val codes = codesFor(input.button)
        val modifier = if (input.stylus) Buttons.MOD_STYLUS else 0

        fun send(
          code: Int,
          at: Point,
        ) = processKey(me, at.x * size.first / 1000, at.y * size.second / 1000, code or modifier)
        send(codes.first, input.down)
        input.drags.forEach { send(codes.second, it) }
        send(codes.third, input.drags.lastOrNull() ?: input.down)
      }
    }
  }

  private fun codesFor(button: PointerButton) =
    when (button) {
      PointerButton.LEFT -> {
        Triple(Buttons.LEFT_BUTTON, Buttons.LEFT_DRAG, Buttons.LEFT_RELEASE)
      }

      PointerButton.MIDDLE -> {
        Triple(Buttons.MIDDLE_BUTTON, Buttons.MIDDLE_DRAG, Buttons.MIDDLE_RELEASE)
      }

      PointerButton.RIGHT -> {
        Triple(Buttons.RIGHT_BUTTON, Buttons.RIGHT_DRAG, Buttons.RIGHT_RELEASE)
      }
    }

  @TestFactory
  fun `random play neither traps nor loses anything on saving`(): List<DynamicTest> {
    val catalogue = PuzzleEngine.instantiate(EngineHooks())
    return (0 until catalogue.gameCount()).map { game ->
      val name = catalogue.gameName(catalogue.gameAt(game))
      DynamicTest.dynamicTest(name) { playAtRandom(game) }
    }
  }

  private fun playAtRandom(game: Int) {
    // A seeded id, so that a failure can be played again.
    val params =
      open().run {
        val me = midendNew(game)
        newGame(me)
        getGameId(me).substringBefore(':')
      }
    val start =
      open().run {
        val me = midendNew(game)
        assertNull(gameId(me, "$params#random-play"))
        newGame(me)
        serialise(me)
      }
    runBlocking {
      checkAll(ITERATIONS, inputs, Arb.boolean()) { played, animate ->
        // A fresh instance each time: one that has trapped is no use for shrinking the failure.
        val midend = open()
        val me = midend.midendNew(game)
        assertNull(midend.deserialise(me, start))
        val size = midend.size(me, 600, 900, userSize = true)
        midend.forceRedraw(me)
        for (input in played) {
          midend.play(me, input, size)
          // Sometimes the next input lands mid-animation, sometimes well after.
          midend.timer(me, if (animate) 1f else 0.01f)
        }

        val saved = midend.serialise(me)
        val restored = midend.midendNew(game)
        assertNull(midend.deserialise(restored, saved))
        withClue("status, undo and redo") {
          assertEquals(midend.status(me), midend.status(restored))
          assertEquals(midend.canUndo(me), midend.canUndo(restored))
          assertEquals(midend.canRedo(me), midend.canRedo(restored))
        }
        assertArrayEquals(saved, midend.serialise(restored))
      }
    }
  }

  private companion object {
    const val ITERATIONS = 50
  }
}
