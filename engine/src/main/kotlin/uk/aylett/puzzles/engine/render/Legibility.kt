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
package uk.aylett.puzzles.engine.render

import uk.aylett.puzzles.engine.PaletteTransform
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Keeps text readable against whatever it is drawn on.
 *
 * Games choose text colours for a light desktop window, and the dark palette is derived from those
 * without knowing which colour ends up on which. Only at the moment of drawing is the pair known,
 * so that is where it is judged. Colours are packed, opaque ARGB.
 */
internal object Legibility {
  /** WCAG 2's minimum for large text and graphical objects, which puzzle clues are. */
  const val MINIMUM_CONTRAST = 3.0

  fun contrast(
    a: Int,
    b: Int,
  ): Double {
    val x = luminance(a)
    val y = luminance(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
  }

  /**
   * [foreground] if it already stands out from [background], and otherwise the colour of the same
   * hue whose lightness is closest to it while reaching [MINIMUM_CONTRAST].
   */
  fun readable(
    foreground: Int,
    background: Int,
  ): Int {
    // A game drawing in the very colour it is drawing on means to show nothing.
    if (foreground == background) return foreground
    if (contrast(foreground, background) >= MINIMUM_CONTRAST) return foreground
    for (step in 1..STEPS) {
      val shift = step.toFloat() / STEPS
      val candidates =
        listOf(-shift, shift)
          .map { PaletteTransform.shiftLightness(foreground, it) }
          .filter { contrast(it, background) >= MINIMUM_CONTRAST }
      if (candidates.isNotEmpty()) return candidates.maxBy { contrast(it, background) }
    }
    // One of black and white always contrasts with anything by more than 4.5.
    return if (contrast(BLACK, background) > contrast(WHITE, background)) BLACK else WHITE
  }

  private fun luminance(argb: Int): Double {
    fun channel(shift: Int): Double {
      val c = ((argb shr shift) and 0xFF) / 255.0
      return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
  }

  private const val STEPS = 100
  private const val BLACK = 0xFF000000.toInt()
  private const val WHITE = 0xFFFFFFFF.toInt()
}
