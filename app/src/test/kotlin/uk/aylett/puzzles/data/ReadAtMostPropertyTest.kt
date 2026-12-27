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
package uk.aylett.puzzles.data

import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class ReadAtMostPropertyTest {
  /** A document provider may hand over as little as it likes each time. */
  private class Dribble(
    bytes: ByteArray,
    private val most: Int,
  ) : InputStream() {
    private val source = ByteArrayInputStream(bytes)

    override fun read(): Int = source.read()

    override fun read(
      b: ByteArray,
      off: Int,
      len: Int,
    ): Int = source.read(b, off, minOf(len, most))
  }

  @Test
  fun `the whole document is read, or none of it if it is over the limit`() {
    runBlocking {
      checkAll(
        Arb.byteArray(Arb.int(0, 40_000), Arb.byte()),
        Arb.int(0, 40_000),
        Arb.int(1, 20_000),
      ) { bytes, limit, chunk ->
        val read = Dribble(bytes, chunk).readAtMost(limit)

        if (bytes.size <= limit) assertArrayEquals(bytes, read) else assertNull(read)
      }
    }
  }
}
