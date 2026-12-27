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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PoolPolicyTest {
  private fun power(
    charging: Boolean = false,
    saving: Boolean = false,
  ) = object : PowerState {
    override val isCharging = charging
    override val isPowerSaving = saving
  }

  @Test
  fun `a kind not played much still keeps five`() {
    listOf(0, 1, 4).forEach { assertEquals(5, PoolPolicy.target(it)) }
  }

  @Test
  fun `a busy kind keeps a tenth more than its busiest day, rounded up`() {
    assertEquals(6, PoolPolicy.target(5))
    assertEquals(11, PoolPolicy.target(10))
    assertEquals(13, PoolPolicy.target(11))
  }

  @Test
  fun `on battery the used game is replaced`() {
    assertEquals(Refill.TOP_UP_ONE, PoolPolicy.refillAfterEmptied(power()))
  }

  @Test
  fun `power saving mode stops the replacement`() {
    assertEquals(Refill.NONE, PoolPolicy.refillAfterEmptied(power(saving = true)))
  }

  @Test
  fun `on charge everything is filled, whether or not power saving is reported`() {
    assertEquals(Refill.FILL_ALL, PoolPolicy.refillAfterEmptied(power(charging = true)))
    assertEquals(
      Refill.FILL_ALL,
      PoolPolicy.refillAfterEmptied(power(charging = true, saving = true)),
    )
  }
}
