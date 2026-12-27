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

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import uk.aylett.puzzles.PuzzlesApplication
import uk.aylett.puzzles.data.AppPreferences
import uk.aylett.puzzles.engine.EngineFailure
import uk.aylett.puzzles.engine.PuzzleEngine

private const val LOG_TAG = "PoolWorker"

/**
 * Generates the games [PuzzlePool] holds, by way of [PoolFiller].
 *
 * It runs on an engine of its own rather than the one the player is using. The engine thread runs
 * one thing at a time and a single generation can take many seconds, so doing this on the shared
 * one would queue the player's next tap behind it. The cost is a second WASM instance for the
 * length of a pass, which is closed afterwards; it deliberately has no [PuzzleEngine.newGameSource],
 * or it would be taking from the pool it is filling.
 *
 * A failure inside the engine (see [EngineFailure]) abandons that game for this pass and carries on
 * with the others on a fresh engine. It is only logged: unlike a player's save there is nothing to
 * preserve, and the next pass tries again.
 */
class PoolWorker(
  context: Context,
  params: WorkerParameters,
) : CoroutineWorker(context, params) {
  private val app = applicationContext as PuzzlesApplication

  override suspend fun doWork(): Result = passes.withLock { run() }

  private suspend fun run(): Result {
    val pool = app.puzzlePool
    when (inputData.getString(MODE)) {
      TOP_UP -> {
        // Checked again here: the work may have waited, and power saving may have begun since.
        if (AndroidPowerState(app).isPowerSaving) return Result.success()
        val key =
          Json.decodeFromString(
            PoolKey.serializer(),
            inputData.getString(KEY) ?: return Result.failure(),
          )
        filler(pool).topUp(key)
      }

      else -> {
        filler(pool).fill(AppPreferences(app).favourites.first())
      }
    }
    return Result.success()
  }

  private fun filler(pool: PuzzlePool) =
    PoolFiller(
      pool = pool,
      newEngine = { PuzzleEngine.create(app) },
      customTypes = { app.customPresetStore.presets(it).first() },
      // Only for the status screen. Names the game, as that is what a person would recognise.
      onProgress = { game, have, want ->
        setProgress(
          workDataOf(PROGRESS_GAME to game, PROGRESS_HAVE to have, PROGRESS_WANT to want),
        )
      },
    )

  companion object {
    // The periodic and on-demand fills have different names, so WorkManager happily runs them at
    // once. Each needs an engine of its own and they would only duplicate each other's work.
    private val passes = Mutex()

    const val MODE = "mode"
    const val KEY = "key"
    const val FILL = "fill"
    const val TOP_UP = "top-up"
    const val PROGRESS_GAME = "game"
    const val PROGRESS_HAVE = "have"
    const val PROGRESS_WANT = "want"
  }
}
