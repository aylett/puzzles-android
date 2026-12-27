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
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import uk.aylett.puzzles.engine.ConfigField
import java.io.File
import java.nio.file.Files

/** Runs the pool alongside a model of it: a set of games per kind, and nothing more. */
class PuzzlePoolPropertyTest {
  @TempDir
  lateinit var dir: File

  private data class Kind(
    val game: String,
    val size: String,
  ) {
    val settings = listOf(ConfigField.Text("Size", "", size))
    val key = PoolKey.of(game, settings)
  }

  private val kinds =
    listOf(Kind("Net", "5"), Kind("Net", "7"), Kind("Light Up", "7"), Kind("Solo", "3"))

  private sealed interface Step {
    data class Put(
      val kind: Int,
    ) : Step

    data class Take(
      val kind: Int,
    ) : Step

    data class Discard(
      val kind: Int,
    ) : Step

    data class Retain(
      val game: String,
      val limits: Map<Int, Int>,
    ) : Step

    /** The app restarting, which must find what it left. */
    data object Reopen : Step
  }

  private val kind = Arb.int(kinds.indices)

  private val step: Arb<Step> =
    Arb.choice(
      kind.map { Step.Put(it) },
      kind.map { Step.Put(it) },
      kind.map { Step.Take(it) },
      kind.map { Step.Discard(it) },
      Arb.bind(
        Arb.element(kinds.map { it.game }),
        Arb.list(Arb.int(-1, 3), kinds.size..kinds.size),
      ) { game, limits ->
        // A limit of -1 stands for the kind not being wanted at all.
        Step.Retain(game, limits.indices.filter { limits[it] >= 0 }.associateWith { limits[it] })
      },
      Arb.constant(Step.Reopen),
    )

  @Test
  fun `the pool hands out each game it was given once, and reports when it runs dry`() {
    runBlocking {
      checkAll(200, Arb.list(step, 0..40)) { steps ->
        val root = Files.createTempDirectory(dir.toPath(), "pool").toFile()
        val emptied = mutableListOf<PoolKey>()
        val missed = mutableListOf<PoolKey>()

        fun open() = PuzzlePool(root, onEmptied = { emptied += it }, onMissed = { missed += it })
        var pool = open()
        val model = kinds.map { mutableSetOf<String>() }
        var made = 0

        for (step in steps) {
          emptied.clear()
          missed.clear()
          var expectEmptied = emptyList<PoolKey>()
          var expectMissed = emptyList<PoolKey>()
          when (step) {
            is Step.Put -> {
              val game = "game ${made++}"
              pool.put(kinds[step.kind].key, game.toByteArray())
              model[step.kind] += game
            }

            is Step.Take -> {
              val asked = kinds[step.kind]
              val had = model[step.kind]
              val taken = pool.take(asked.game, asked.settings)?.decodeToString()
              if (had.isEmpty()) {
                assertEquals(null, taken)
                expectMissed = listOf(asked.key)
              } else {
                assertTrue(had.remove(taken), "handed out $taken, which was not waiting")
                if (had.isEmpty()) expectEmptied = listOf(asked.key)
              }
            }

            is Step.Discard -> {
              pool.discard(kinds[step.kind].key)
              model[step.kind].clear()
            }

            is Step.Retain -> {
              val mine = kinds.indices.filter { kinds[it].game == step.game }
              pool.retain(
                step.game,
                step.limits.filterKeys { it in mine }.mapKeys { kinds[it.key].key.id },
              )
              // Which of them go is by age, to the millisecond, so only the number is checked.
              mine.forEach { i ->
                val keep = step.limits[i] ?: 0
                val left = minOf(keep, model[i].size)
                assertEquals(left, pool.count(kinds[i].key))
                val remaining =
                  generateSequence { pool.take(kinds[i].game, kinds[i].settings) }
                    .map { it.decodeToString() }
                    .toList()
                assertEquals(left, remaining.size)
                assertTrue(model[i].containsAll(remaining))
                model[i].retainAll(remaining.toSet())
                remaining.forEach { pool.put(kinds[i].key, it.toByteArray()) }
              }
              emptied.clear()
              missed.clear()
            }

            Step.Reopen -> {
              pool = open()
            }
          }
          assertEquals(expectEmptied, emptied)
          assertEquals(expectMissed, missed)
          kinds.indices.forEach { assertEquals(model[it].size, pool.count(kinds[it].key)) }
        }
      }
    }
  }
}
