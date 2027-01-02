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

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uk.aylett.puzzles.engine.render.BitmapDrawingSink
import uk.aylett.puzzles.engine.render.Legibility
import java.util.Locale

/**
 * Plays a little of every puzzle, in light and dark, and measures every piece of text it draws from
 * the pixels themselves: the glyphs against what was under them just before.
 *
 * Only text is judged. Nothing tells us which shapes carry meaning and which are decoration.
 */
@RunWith(AndroidJUnit4::class)
class ReadabilityTest {
  private class Measure(
    private val real: BitmapDrawingSink,
    private val size: () -> Pair<Int, Int>,
  ) : DrawingSink by real {
    /** The best contrast seen for each colour of text on each background. */
    val seen = mutableMapOf<Pair<Int, Int>, Pair<Double, String>>()
    private var before = IntArray(0)
    private var after = IntArray(0)

    override fun drawText(
      x: Int,
      y: Int,
      fontType: Int,
      fontSize: Int,
      align: Int,
      colour: Int,
      text: String,
    ) {
      // Generous, as only the pixels that change are looked at.
      val reach = fontSize * (text.length + 1)
      val area = Rect(x - reach, y - 2 * fontSize, x + reach, y + fontSize)
      area.set(area.left * SCALE, area.top * SCALE, area.right * SCALE, area.bottom * SCALE)
      val (width, height) = size()
      if (!area.intersect(0, 0, width, height)) return
      val count = area.width() * area.height()
      if (before.size < count) {
        before = IntArray(count)
        after = IntArray(count)
      }
      real.copyPixels(area, before)
      real.drawText(x, y, fontType, fontSize, align, colour, text)
      real.copyPixels(area, after)

      var best = 0.0
      var background = 0
      for (i in 0 until count) {
        if (before[i] == after[i]) continue
        val contrast = Legibility.contrast(before[i], after[i])
        if (contrast > best) {
          best = contrast
          background = before[i]
        }
      }
      if (best == 0.0) return
      val key = colour to background
      if (best > (seen[key]?.first ?: 0.0)) seen[key] = best to text
    }
  }

  @Test
  fun textIsReadableInLight() = judge(dark = false)

  @Test
  fun textIsReadableInDark() = judge(dark = true)

  private fun judge(dark: Boolean) {
    // One instance for every puzzle, as in the app: each has megabytes of memory of its own.
    val hooks = EngineHooks()
    val midend = PuzzleEngine.instantiate(hooks)
    val faults =
      (0 until midend.gameCount()).flatMap { game ->
        val name = midend.gameName(midend.gameAt(game))
        midend.play(hooks, game, dark).map { "$name: $it" }
      }
    // One line, as CI's summary of a failure shows only the first.
    assertTrue("${faults.size} hard to read: ${faults.joinToString("; ")}", faults.isEmpty())
  }

  private fun WasmMidend.play(
    hooks: EngineHooks,
    game: Int,
    dark: Boolean,
  ): List<String> {
    val midend = this
    var drawn = 0 to 0
    val sink = BitmapDrawingSink(onFrame = { _, _ -> }, onStatus = {})
    val measure = Measure(sink) { drawn }
    hooks.drawingSink = measure
    val me = midend.midendNew(game)

    // A seeded id, so that a failure can be seen again.
    midend.newGame(me)
    val params = midend.getGameId(me).substringBefore(':')
    check(midend.gameId(me, "$params#readability") == null)
    midend.newGame(me)

    sink.useScale(SCALE)
    val (width, height) = midend.size(me, WIDTH, HEIGHT, userSize = true)
    drawn = width * SCALE to height * SCALE
    sink.resize(drawn.first, drawn.second, SCALE)
    val scheme = ColourScheme.forSeed(dark, params)
    sink.setPalette(
      PaletteTransform.palette(scheme) {
        hooks.defaultColour = it
        midend.colours(me)
      },
    )
    midend.forceRedraw(me)

    fun send(
      button: Int,
      x: Int = 0,
      y: Int = 0,
    ) {
      midend.processKey(me, x, y, button)
      // Long enough for any animation to finish.
      midend.timer(me, 1f)
    }

    fun click(
      x: Int,
      y: Int,
      right: Boolean,
    ) {
      send(if (right) Buttons.RIGHT_BUTTON else Buttons.LEFT_BUTTON, x, y)
      send(if (right) Buttons.RIGHT_RELEASE else Buttons.LEFT_RELEASE, x, y)
    }

    // Number keys highlight, enter and pencil in; the arrows bring up the cursor.
    "0123456789".forEach { send(it.code) }
    listOf(Buttons.CURSOR_RIGHT, Buttons.CURSOR_DOWN, Buttons.CURSOR_SELECT).forEach { send(it) }
    // Clicks all over, clue margins included, which grey clues out and make mistakes.
    for (row in 0 until CLICKS) {
      for (column in 0 until CLICKS) {
        val x = width * (2 * column + 1) / (2 * CLICKS)
        val y = height * (2 * row + 1) / (2 * CLICKS)
        click(x, y, right = (row + column) % 2 == 0)
        send(('1'.code) + (row + column) % 9)
      }
      midend.forceRedraw(me)
    }
    midend.solve(me)
    midend.timer(me, 1f)
    midend.forceRedraw(me)
    midend.midendFree(me)

    return measure.seen
      .filterValues { (contrast, _) -> contrast < Legibility.MINIMUM_CONTRAST - ROUNDING }
      .map { (key, worst) ->
        val (colour, background) = key
        String.format(
          Locale.ROOT,
          "'%s' colour %d on #%06X is %.2f:1",
          worst.second,
          colour,
          background and 0xFFFFFF,
          worst.first,
        )
      }
  }

  private companion object {
    const val SCALE = 2
    const val WIDTH = 500
    const val HEIGHT = 800
    const val CLICKS = 10

    /** Small glyphs may have no pixel fully covered. */
    const val ROUNDING = 0.2
  }
}
