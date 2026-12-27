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

import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

/**
 * Presets are played transposed to suit a phone held upright, on the understanding that every
 * puzzle with a width and a height accepts them the other way round. This holds the module to it.
 */
class PortraitPresetTest {
  private val midend = PuzzleEngine.instantiate(EngineHooks())

  private fun presets(menu: Int): List<Pair<String, Int>> =
    (0 until midend.presetMenuNEntries(menu)).flatMap { i ->
      val submenu = midend.presetMenuEntrySubmenu(menu, i)
      if (submenu != 0) {
        presets(submenu)
      } else {
        listOf(midend.presetMenuEntryTitle(menu, i) to midend.presetMenuEntryParams(menu, i))
      }
    }

  /** Only names and text values matter to [transposed]. */
  private fun fields(cfg: Int): List<ConfigField> =
    generateSequence(0) { it + 1 }
      .takeWhile { midend.configItemType(cfg, it) != ConfigType.END }
      .map { i ->
        val name = midend.configItemName(cfg, i)
        if (midend.configItemType(cfg, i) == ConfigType.STRING) {
          ConfigField.Text(name, "", midend.configItemStringValue(cfg, i))
        } else {
          ConfigField.Toggle(name, "", false)
        }
      }.toList()

  @TestFactory
  fun `every preset is accepted the other way round`(): List<DynamicTest> =
    (0 until midend.gameCount()).map { game ->
      DynamicTest.dynamicTest(midend.gameName(midend.gameAt(game))) {
        val me = midend.midendNew(game)
        for ((title, params) in presets(midend.getPresets(me))) {
          midend.setParams(me, params)
          val (cfg, _) = midend.getConfig(me, ConfigSection.SETTINGS)
          val swapped = transposed(fields(cfg))
          swapped?.forEachIndexed { i, field ->
            if (field is ConfigField.Text) midend.configItemSetString(cfg, i, field.value)
          }
          if (swapped != null) {
            assertNull(midend.setConfig(me, ConfigSection.SETTINGS, cfg), title)
          }
          midend.freeCfg(cfg)
        }
        midend.midendFree(me)
      }
    }
}
