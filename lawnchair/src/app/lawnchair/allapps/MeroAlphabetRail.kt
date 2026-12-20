/*
 * Copyright 2026, Mero Launcher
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
package app.lawnchair.allapps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import app.lawnchair.util.AlphabetRailColors
import app.lawnchair.util.alphabetRailColors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The alphabetical rail down the right edge of the app drawer, the thumb pill and the letter
 * circle that appears while the rail is held.
 *
 * The rail itself is the right hand strip of this view; touches outside that strip fall through to
 * the list underneath, and the circle is drawn as an overlay that never takes a touch.
 */
class MeroAlphabetRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private val railWidth = dp(28f)
    private val railInset = dp(8f)

    private val pillWidth = dp(3f)
    private val pillHeight = dp(36f)
    private val pillRadius = dp(2f)
    private val pillEdgeInset = dp(1f)

    private val circleRadius = dp(34f)
    private val circleFromRight = dp(68f)
    private val circleLetterSize = dp(30f)
    private val circleClamp = dp(4f)
    private val shadowRadius = dp(8f)
    private val shadowOffset = dp(2f)

    private val maxRailLetterSize = dp(11f)

    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val circleLetterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = circleLetterSize
    }
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillBounds = RectF()

    private var sections: List<String> = emptyList()
    private var positions: List<Int> = emptyList()
    private var recyclerView: RecyclerView? = null

    /** Index of the letter under the finger, or -1 when the rail is not held. */
    private var heldIndex = -1
    private var pillVisible = false
    private var scrollFraction = 0f

    init {
        // Only the rail strip takes touches; the rest of the view is transparent to them.
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    private fun dp(value: Float): Float = value * density

    fun setRecyclerView(recyclerView: RecyclerView?) {
        if (this.recyclerView === recyclerView) {
            return
        }
        this.recyclerView?.removeOnScrollListener(scrollListener)
        this.recyclerView = recyclerView
        recyclerView?.addOnScrollListener(scrollListener)
    }

    fun setSections(names: List<String>, positions: List<Int>) {
        if (names == sections && positions == this.positions) {
            return
        }
        sections = names
        this.positions = positions
        if (heldIndex >= sections.size) {
            heldIndex = -1
        }
        invalidate()
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            updateScrollFraction(recyclerView)
            if (heldIndex < 0) {
                // A normal scroll shows the pill and nothing else.
                pillVisible = true
                invalidate()
            }
        }

        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE && heldIndex < 0) {
                pillVisible = false
                invalidate()
            }
        }
    }

    private fun updateScrollFraction(recyclerView: RecyclerView) {
        val range = recyclerView.computeVerticalScrollRange() - recyclerView.height
        val offset = recyclerView.computeVerticalScrollOffset()
        scrollFraction = if (range <= 0) 0f else (offset.toFloat() / range).coerceIn(0f, 1f)
    }

    private val railLeft: Float
        get() = width - railWidth

    /** The list's own bounds inside this view, so the rail matches the list exactly. */
    private val listTop: Float
        get() = recyclerView?.let { (it.top - top).toFloat() } ?: 0f

    private val listBottom: Float
        get() = recyclerView?.let { (it.bottom - top).toFloat() } ?: height.toFloat()

    private val railTop: Float
        get() = listTop + railInset

    private val railBottom: Float
        get() = listBottom - railInset

    private val railHeight: Float
        get() = (railBottom - railTop).coerceAtLeast(1f)

    private val rowHeight: Float
        get() = if (sections.isEmpty()) railHeight else railHeight / sections.size

    private fun rowCentre(index: Int): Float = railTop + rowHeight * (index + 0.5f)

    private fun letterAt(y: Float): Int {
        if (sections.isEmpty()) {
            return -1
        }
        return ((y - railTop) / rowHeight).toInt().coerceIn(0, sections.size - 1)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sections.isEmpty() || recyclerView == null) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x < railLeft) {
                    // Not on the rail: let the list have the gesture.
                    return false
                }
                heldIndex = letterAt(event.y)
                jumpTo(heldIndex)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (heldIndex < 0) {
                    return false
                }
                val index = letterAt(event.y)
                if (index != heldIndex) {
                    heldIndex = index
                    jumpTo(index)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (heldIndex < 0) {
                    return false
                }
                // No fade, no linger: the circle goes with the finger.
                heldIndex = -1
                invalidate()
                return true
            }
        }
        return heldIndex >= 0
    }

    private fun jumpTo(index: Int) {
        val position = positions.getOrNull(index) ?: return
        recyclerView?.stopScroll()
        recyclerView?.scrollToPosition(position)
    }

    override fun onDraw(canvas: Canvas) {
        if (sections.isEmpty()) {
            return
        }
        val colors = alphabetRailColors(context)
        val held = heldIndex

        if (pillVisible || held >= 0) {
            drawPill(canvas, colors, held >= 0)
        }

        val letterSize = min(maxRailLetterSize, 0.78f * rowHeight)
        letterPaint.textSize = letterSize
        val metrics = letterPaint.fontMetrics
        val baselineOffset = -(metrics.ascent + metrics.descent) / 2f
        val centreX = railLeft + railWidth / 2f

        for (index in sections.indices) {
            letterPaint.color = if (index == held) colors.accent else colors.muted
            val centreY = rowCentre(index)
            canvas.drawText(sections[index], centreX, centreY + baselineOffset, letterPaint)
        }

        if (held >= 0) {
            drawCircle(canvas, colors, sections[held], rowCentre(held))
        }
    }

    private fun drawPill(canvas: Canvas, colors: AlphabetRailColors, held: Boolean) {
        val right = width - pillEdgeInset
        val left = right - pillWidth
        val top = railTop + ((railHeight - pillHeight).coerceAtLeast(0f)) * scrollFraction
        pillBounds.set(left, top, right, top + pillHeight)
        pillPaint.color = if (held) {
            Color.argb(204, Color.red(colors.accent), Color.green(colors.accent), Color.blue(colors.accent))
        } else {
            Color.argb(102, Color.red(colors.pill), Color.green(colors.pill), Color.blue(colors.pill))
        }
        canvas.drawRoundRect(pillBounds, pillRadius, pillRadius, pillPaint)
    }

    private fun drawCircle(
        canvas: Canvas,
        colors: AlphabetRailColors,
        letter: String,
        centreY: Float,
    ) {
        val cx = width - circleFromRight
        val minY = railTop + circleRadius + circleClamp
        val maxY = railBottom - circleRadius - circleClamp
        val cy = if (maxY > minY) centreY.coerceIn(minY, maxY) else (railTop + railBottom) / 2f

        // Soft shadow, drawn by hand so the view stays hardware accelerated.
        shadowPaint.color = Color.BLACK
        var step = shadowRadius
        while (step >= 1f) {
            val alpha = (34 * (1f - step / shadowRadius)).roundToInt().coerceIn(0, 34)
            shadowPaint.alpha = alpha
            canvas.drawCircle(cx, cy + shadowOffset, circleRadius + step, shadowPaint)
            step -= 1f
        }

        circlePaint.color = colors.circleFill
        canvas.drawCircle(cx, cy, circleRadius, circlePaint)

        circleLetterPaint.color = colors.circleLetter
        val metrics = circleLetterPaint.fontMetrics
        canvas.drawText(letter, cx, cy - (metrics.ascent + metrics.descent) / 2f, circleLetterPaint)
    }
}
