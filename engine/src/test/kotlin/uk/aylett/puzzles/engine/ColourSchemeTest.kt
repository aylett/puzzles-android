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
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class ColourSchemeTest {
  private val hooks = EngineHooks()
  private val midend = PuzzleEngine.instantiate(hooks)

  /**
   * The mid-end asserts that every colour a game derives from the background is in range, and a
   * failed assertion takes the engine with it. The seed is the game id, so any string may arrive.
   */
  @Test
  fun `every puzzle accepts the background of any scheme`() {
    val games = (0 until midend.gameCount()).map { midend.midendNew(it) }
    runBlocking {
      // There are only 360 hues, so this many seeds reaches very nearly all of them.
      checkAll(2000, Arb.string(), Arb.boolean()) { seed, dark ->
        hooks.defaultColour = ColourScheme.forSeed(dark, seed).background
        games.forEach { midend.colours(it) }
      }
    }
  }
}
