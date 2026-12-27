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
package uk.aylett.puzzles.pool

import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import uk.aylett.puzzles.data.CustomPreset
import uk.aylett.puzzles.data.StoredField
import uk.aylett.puzzles.engine.ConfigField
import uk.aylett.puzzles.engine.ConfigForm
import uk.aylett.puzzles.engine.EngineFailure
import uk.aylett.puzzles.engine.GameInfo
import uk.aylett.puzzles.engine.PresetEntry
import uk.aylett.puzzles.engine.PuzzleEngine
import uk.aylett.puzzles.engine.PuzzleSession
import java.io.File
import java.nio.file.Files

/**
 * Refilling the pool, over made-up catalogues of puzzles whose only setting is a size. A generated
 * game says which puzzle and size it was made for, so one filed under the wrong kind shows.
 */
class PoolFillerPropertyTest {
  @TempDir
  lateinit var dir: File

  /** Sizes may repeat between these, as a custom type or the default may match a preset. */
  private data class Puzzle(
    val default: Int,
    val presets: List<Int>,
    /** The presets that sit in a submenu. */
    val nested: List<Int>,
    val custom: List<Int>,
    val favourite: Boolean,
    val configurable: Boolean,
    val broken: Boolean,
    /** Games already pooled, by size, some of which may not be wanted any more. */
    val pooled: List<Int>,
    /** How many games of each size from 1 were asked for in a day. */
    val played: List<Int> = emptyList(),
  ) {
    val wanted = (listOf(default) + presets + nested + custom).toSet()
  }

  private val size = Arb.int(1, 6)

  private fun puzzles(broken: Arb<Boolean>) =
    Arb.list(
      Arb.bind(
        size,
        Arb.list(size, 0..2),
        Arb.list(size, 0..2),
        Arb.list(size, 0..2),
        Arb.boolean(),
        Arb.boolean(),
        broken,
        Arb.list(size, 0..25),
        Arb.list(Arb.int(0, 12), 6..6),
      ) { default, presets, nested, custom, favourite, configurable, isBroken, pooled, played ->
        Puzzle(default, presets, nested, custom, favourite, configurable, isBroken, pooled, played)
      },
      1..3,
    )

  private fun name(index: Int) = "Puzzle $index"

  private fun settings(size: Int) = listOf(ConfigField.Text("Size", "", "$size"))

  private fun key(
    index: Int,
    size: Int,
  ) = PoolKey.of(name(index), settings(size))

  private fun custom(size: Int) = CustomPreset("", listOf(StoredField("Size", "$size")))

  private inner class Fixture(
    val puzzles: List<Puzzle>,
  ) {
    val pool = PuzzlePool(Files.createTempDirectory(dir.toPath(), "pool").toFile())
    val generated = mutableListOf<String>()
    var enginesMade = 0
    var enginesClosed = 0
    var afterEach: suspend () -> Unit = {}

    init {
      puzzles.forEachIndexed { index, puzzle ->
        // Asked for while the pool was still empty, which counts and takes nothing.
        puzzle.played.forEachIndexed { size, times ->
          repeat(times) { pool.take(name(index), settings(size + 1)) }
        }
        puzzle.pooled.forEach { pool.put(key(index, it), "$index:$it".toByteArray()) }
      }
    }

    val filler =
      PoolFiller(
        pool = pool,
        newEngine = { engine() },
        customTypes = { asked -> puzzles[asked.substringAfter(' ').toInt()].custom.map(::custom) },
        onProgress = { _, _, _ -> afterEach() },
      )

    private fun engine(): PuzzleEngine {
      enginesMade++
      val engine = mockk<PuzzleEngine>()
      every { engine.games } returns
        puzzles.mapIndexed { index, puzzle ->
          GameInfo(index, name(index), false, puzzle.configurable, false)
        }
      every { engine.close() } answers { enginesClosed++ }
      coEvery { engine.openGame(any()) } answers { session(firstArg()) }
      return engine
    }

    private fun session(index: Int): PuzzleSession {
      val puzzle = puzzles[index]
      var current = puzzle.default
      val session = mockk<PuzzleSession>()
      coEvery { session.config(any()) } answers { ConfigForm("", settings(current)) }
      coEvery { session.presets() } returns
        puzzle.presets.indices.map { PresetEntry.Preset("", it) } +
        PresetEntry.Submenu(
          "",
          puzzle.nested.indices.map { PresetEntry.Preset("", puzzle.presets.size + it) },
        )
      coEvery { session.selectPresetParams(any()) } answers {
        current = (puzzle.presets + puzzle.nested)[firstArg()]
      }
      coEvery { session.selectSettings(any()) } answers {
        current = (firstArg<List<ConfigField>>().single() as ConfigField.Text).value.toInt()
        null
      }
      coEvery { session.generateSave() } answers {
        if (puzzle.broken) throw EngineFailure(IllegalStateException("trap"), "")
        generated += name(index)
        "$index:$current".toByteArray()
      }
      every { session.close() } answers {}
      return session
    }

    fun favourites() =
      puzzles.indices
        .filter { puzzles[it].favourite }
        .map(::name)
        .toSet()

    fun contents(
      index: Int,
      size: Int,
    ) = generateSequence { pool.take(name(index), settings(size)) }
      .map { it.decodeToString() }
      .toList()
  }

  @Test
  fun `filling brings every wanted kind up to its target and drops the rest`() {
    runBlocking {
      checkAll(100, puzzles(broken = Arb.boolean())) { puzzles ->
        val fixture = Fixture(puzzles)
        fixture.filler.fill(fixture.favourites())
        val made = fixture.generated.size

        // A second pass has nothing to do, unless it is retrying a broken puzzle.
        fixture.filler.fill(fixture.favourites())
        assertEquals(made, fixture.generated.size)
        assertEquals(fixture.enginesMade, fixture.enginesClosed, "engines left open")

        // Favourites are done first, in case the pass is cut short.
        val order = fixture.generated.map { it in fixture.favourites() }
        assertEquals(order.sortedDescending(), order)

        puzzles.forEachIndexed { index, puzzle ->
          // A broken generator only shows itself if some kind is short.
          val fails =
            puzzle.broken &&
              puzzle.wanted.any { size ->
                puzzle.pooled.count { it == size } < PoolPolicy.target(puzzle.played[size - 1])
              }
          for (size in 1..6) {
            val had = puzzle.pooled.count { it == size }
            val target = PoolPolicy.target(puzzle.played[size - 1])
            val found = fixture.contents(index, size)
            val about = "${name(index)} size $size of $puzzle"
            when {
              // Left as they were: a puzzle that failed part way must not lose its games.
              !puzzle.configurable || fails -> assertEquals(had, found.size, about)

              size !in puzzle.wanted -> assertEquals(0, found.size, about)

              // A surplus is left to be used up.
              else -> assertEquals(maxOf(had, target), found.size, about)
            }
            assertTrue(found.all { it == "$index:$size" })
          }
        }
      }
    }
  }

  @Test
  fun `topping up makes exactly one game, of the kind asked for`() {
    runBlocking {
      checkAll(100, puzzles(broken = Arb.boolean().map { false }), size) { puzzles, size ->
        val fixture = Fixture(puzzles)

        fixture.filler.topUp(key(0, size))

        assertEquals(1, fixture.generated.size)
        assertEquals(puzzles[0].pooled.count { it == size } + 1, fixture.pool.count(key(0, size)))
        assertEquals(fixture.enginesMade, fixture.enginesClosed)
      }
    }
  }

  @Test
  fun `a key that no longer means anything is not topped up`() {
    val fixture =
      Fixture(
        listOf(Puzzle(3, emptyList(), emptyList(), emptyList(), false, true, false, emptyList())),
      )
    val renamed = PoolKey(name(0), listOf(StoredField("Dimensions", "3")))

    runBlocking {
      fixture.filler.topUp(PoolKey("No such puzzle", emptyList()))
      // The settings cannot be applied, so what would be made belongs to some other key.
      fixture.filler.topUp(renamed)
    }

    assertEquals(emptyList<String>(), fixture.generated)
  }

  @Test
  fun `a pass that is stopped ends with the game in hand`() {
    val fixture =
      Fixture(
        listOf(Puzzle(3, listOf(4), emptyList(), emptyList(), false, true, false, emptyList())),
      )

    runBlocking {
      fixture.afterEach = {
        if (fixture.generated.size == 3) {
          currentCoroutineContext().job.cancel(CancellationException("unplugged"))
        }
      }
      launch { fixture.filler.fill(emptySet()) }.join()
    }

    assertEquals(3, fixture.generated.size)
    assertEquals(3, fixture.pool.count(key(0, 3)))
    assertEquals(fixture.enginesMade, fixture.enginesClosed)
  }
}
