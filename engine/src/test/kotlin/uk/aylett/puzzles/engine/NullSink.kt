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

/** Draws nothing. Blitter handles must still be distinct and non-zero, as the games keep them. */
internal class NullSink(
  private val nextBlitter: () -> Int,
) : DrawingSink {
  override fun startDraw() = Unit

  override fun endDraw() = Unit

  override fun drawText(
    x: Int,
    y: Int,
    fontType: Int,
    fontSize: Int,
    align: Int,
    colour: Int,
    text: String,
  ) = Unit

  override fun drawRect(
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    colour: Int,
  ) = Unit

  override fun drawLine(
    x1: Int,
    y1: Int,
    x2: Int,
    y2: Int,
    colour: Int,
  ) = Unit

  override fun drawPolygon(
    coords: IntArray,
    fillColour: Int,
    outlineColour: Int,
  ) = Unit

  override fun drawCircle(
    cx: Int,
    cy: Int,
    radius: Int,
    fillColour: Int,
    outlineColour: Int,
  ) = Unit

  override fun drawThickLine(
    thickness: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    colour: Int,
  ) = Unit

  override fun drawUpdate(
    x: Int,
    y: Int,
    w: Int,
    h: Int,
  ) = Unit

  override fun clip(
    x: Int,
    y: Int,
    w: Int,
    h: Int,
  ) = Unit

  override fun unclip() = Unit

  override fun statusBar(text: String) = Unit

  override fun blitterNew(
    w: Int,
    h: Int,
  ): Int = nextBlitter()

  override fun blitterFree(handle: Int) = Unit

  override fun blitterSave(
    handle: Int,
    x: Int,
    y: Int,
  ) = Unit

  override fun blitterLoad(
    handle: Int,
    x: Int,
    y: Int,
  ) = Unit
}
