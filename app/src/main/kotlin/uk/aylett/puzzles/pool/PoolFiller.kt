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

import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uk.aylett.puzzles.data.CustomPreset
import uk.aylett.puzzles.engine.ConfigSection
import uk.aylett.puzzles.engine.EngineFailure
import uk.aylett.puzzles.engine.GameInfo
import uk.aylett.puzzles.engine.PresetEntry
import uk.aylett.puzzles.engine.PuzzleEngine
import uk.aylett.puzzles.engine.PuzzleSession

private const val LOG_TAG = "PoolFiller"

/**
 * Decides what [pool] should hold and generates what it lacks. Apart from [PoolWorker] so that it
 * can be tested without WorkManager or the WASM module.
 */
class PoolFiller(
  private val pool: PuzzlePool,
  /** Builds an engine for this filler alone, which closes it when done. */
  private val newEngine: suspend () -> PuzzleEngine,
  private val customTypes: suspend (String) -> List<CustomPreset>,
  private val onProgress: suspend (game: String, have: Int, want: Int) -> Unit = { _, _, _ -> },
) {
  /** Replaces the one game just taken. */
  suspend fun topUp(key: PoolKey) = withEngines { engines -> topUp(engines, key) }

  /** Brings every pool to its target, and drops those no longer wanted. */
  suspend fun fill(favourites: Set<String>) = withEngines { engines -> fill(engines, favourites) }

  private suspend fun withEngines(block: suspend (EngineSupplier) -> Unit) {
    val supplier = EngineSupplier()
    try {
      block(supplier)
    } finally {
      supplier.discard()
    }
  }

  private inner class EngineSupplier {
    private var engine: PuzzleEngine? = null

    suspend fun get(): PuzzleEngine = engine ?: newEngine().also { engine = it }

    /** After an [EngineFailure] the heap is suspect: drop the engine and build a new one on demand. */
    fun discard() {
      runCatching { engine?.close() }
        .onFailure { Log.w(LOG_TAG, "Could not close the pool's engine", it) }
      engine = null
    }
  }

  private suspend fun topUp(
    engines: EngineSupplier,
    key: PoolKey,
  ) {
    val game = engines.get().games.firstOrNull { it.name == key.game } ?: return
    val session = engines.get().openGame(game.index)
    try {
      val target =
        Target(key) { s ->
          val current = s.config(ConfigSection.SETTINGS).fields
          s.selectSettings(CustomPreset("", key.settings).applyTo(current))
        }
      target.select(session)
      // Labels can change between versions; a key that no longer lands on itself would put the game
      // where nothing will ever look for it.
      if (PoolKey.of(game.name, session.config(ConfigSection.SETTINGS).fields) != key) return
      generate(session, target, pool.count(key) + 1)
    } finally {
      closeQuietly(session)
    }
  }

  private suspend fun fill(
    engines: EngineSupplier,
    favourites: Set<String>,
  ) {
    // Favourites first: they have the bigger allowance and are the ones most likely to be wanted
    // if this pass is cut short.
    val games = engines.get().games.sortedBy { it.name !in favourites }
    for (game in games) {
      currentCoroutineContext().ensureActive()
      val custom = customTypes(game.name)
      val target = PoolPolicy.target(game.name in favourites)
      try {
        fillGame(engines.get(), game, custom, target)
      } catch (e: EngineFailure) {
        Log.w(LOG_TAG, "Giving up on ${game.name} for this pass", e)
        engines.discard()
      }
    }
  }

  private suspend fun fillGame(
    engine: PuzzleEngine,
    game: GameInfo,
    custom: List<CustomPreset>,
    perKind: Int,
  ) {
    if (!game.canConfigure) return
    val session = engine.openGame(game.index)
    try {
      val targets = targets(session, game, custom)
      for (target in targets) {
        generate(session, target, perKind)
      }
      // Only once the whole game has been enumerated: a game that failed part way would otherwise
      // look as if its other kinds were no longer wanted, and have their pools deleted.
      pool.retain(game.name, targets.associate { it.key.id to perKind })
    } finally {
      closeQuietly(session)
    }
  }

  /** How to put a session's parameters on one kind of game. */
  private class Target(
    val key: PoolKey,
    val select: suspend (PuzzleSession) -> Unit,
  )

  /**
   * Every kind of game worth keeping: the game's default, each of its presets (in every submenu),
   * and the player's stored custom types, each de-duplicated by [PoolKey] because a custom type can
   * coincide with a preset's parameters.
   */
  private suspend fun targets(
    session: PuzzleSession,
    game: GameInfo,
    custom: List<CustomPreset>,
  ): List<Target> {
    val found = LinkedHashMap<String, Target>()

    suspend fun add(select: suspend (PuzzleSession) -> Unit) {
      select(session)
      val key = PoolKey.of(game.name, session.config(ConfigSection.SETTINGS).fields)
      found.putIfAbsent(key.id, Target(key, select))
    }

    suspend fun walk(entries: List<PresetEntry>) {
      for (entry in entries) {
        when (entry) {
          is PresetEntry.Submenu -> walk(entry.entries)
          is PresetEntry.Preset -> add { it.selectPresetParams(entry.id) }
        }
      }
    }
    // What a new session starts with, which is what a first game is generated for.
    val defaults = session.config(ConfigSection.SETTINGS).fields
    add { it.selectSettings(defaults) }
    walk(session.presets())
    for (preset in custom) {
      add { s -> s.selectSettings(preset.applyTo(s.config(ConfigSection.SETTINGS).fields)) }
    }
    return found.values.toList()
  }

  private suspend fun generate(
    session: PuzzleSession,
    target: Target,
    upTo: Int,
  ) {
    if (pool.count(target.key) >= upTo) return
    target.select(session)
    // The count is read afresh each time rather than worked out once: games are also being taken
    // meanwhile, and a pass that overlapped another would otherwise make twice as many.
    while (pool.count(target.key) < upTo) {
      // One game per engine task, and the check between them, so that a pass the system stops
      // (the charger was unplugged) ends after at most the game in hand.
      currentCoroutineContext().ensureActive()
      pool.put(target.key, session.generateSave())
      onProgress(target.key.game, pool.count(target.key), upTo)
    }
  }

  private fun closeQuietly(session: PuzzleSession) {
    runCatching { session.close() }
      .onFailure { Log.w(LOG_TAG, "Closing a session failed", it) }
  }
}
