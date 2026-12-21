package app.lawnchair.smartspace

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.smartspace.provider.SmartspaceProvider
import app.lawnchair.util.repeatOnAttached
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class BcSmartspaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    var previewMode: Boolean = false,
) : FrameLayout(context, attrs) {

    private val provider = SmartspaceProvider.INSTANCE.get(context)

    private lateinit var viewPager: ViewPager
    private lateinit var indicator: PageIndicator
    private lateinit var itemRow: LinearLayout
    private val adapter = CardPagerAdapter(context)
    private var scrollState = ViewPager.SCROLL_STATE_IDLE
    private var pendingTargets: List<SmartspaceTarget>? = null
    private var runningAnimation: Animator? = null
    private var appliedFactor = 0f
    private val originalTextSizes = WeakHashMap<TextView, Float>()
    private lateinit var readout: TextView

    override fun onFinishInflate() {
        super.onFinishInflate()
        viewPager = findViewById<ViewPager>(R.id.smartspace_card_pager)!!
        itemRow = findViewById<LinearLayout>(R.id.smartspace_item_row)!!
        viewPager.isSaveEnabled = false
        indicator = findViewById<PageIndicator>(R.id.smartspace_page_indicator)!!

        viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(
                position: Int,
                positionOffset: Float,
                positionOffsetPixels: Int,
            ) {
                indicator.setPageOffset(position, positionOffset)
            }

            override fun onPageSelected(position: Int) {
            }

            override fun onPageScrollStateChanged(state: Int) {
                scrollState = state
                if (state == 0) {
                    pendingTargets?.let {
                        pendingTargets = null
                        onSmartspaceTargetsUpdate(it)
                    }
                }
            }
        })

        readout = TextView(context).apply {
            setTextColor(0xE6FFFFFF.toInt())
            setBackgroundColor(0x59000000)
            textSize = 7f
            setPadding(6, 2, 6, 2)
            isClickable = false
            isFocusable = false
        }
        addView(
            readout,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START),
        )

        val targets = if (previewMode) provider.previewTargets else provider.targets
        repeatOnAttached {
            viewPager.adapter = adapter
            targets
                .onEach(::onSmartspaceTargetsUpdate)
                .launchIn(this)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(heightMeasureSpec)
        val availableWidth = MeasureSpec.getSize(widthMeasureSpec)
        if (available <= 0 || availableWidth <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }

        // The size setting scales the strip's text, and the strip fills the cell the workspace
        // gives it. Scaling the whole view instead meant the strip was shrunk to fit a cell that
        // is shorter than its design height, and because the setting was capped by that same
        // shrink every step from Normal upwards came out at the same size.
        val factor = fittedSizeFactor(available)
        if (factor != appliedFactor) {
            appliedFactor = factor
            applyTextScale(factor)
        }
        val designHeight = resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_height)
        val height = min(available, (designHeight * factor).roundToInt())
        super.onMeasure(
            makeMeasureSpec(availableWidth, EXACTLY),
            makeMeasureSpec(height, EXACTLY),
        )
        updateReadout(available, height, factor)
    }

    /**
     * The size setting, held back to what the cell can actually show: the text block at its
     * design size needs [SIZE_BASE_DP] dp, so a cell shorter than that shrinks the strip instead
     * of clipping it.
     */
    private fun fittedSizeFactor(available: Int): Float {
        val base = SIZE_BASE_DP * resources.displayMetrics.density
        val fits = available / base
        return min(sizeFactor(), fits).coerceIn(MIN_SIZE_FACTOR, MAX_SIZE_FACTOR)
    }

    /** Scales every text in the strip, so all cards follow the setting, not only the first one. */
    private fun applyTextScale(factor: Float) {
        scaleTextIn(viewPager, factor)
        scaleTextIn(itemRow, factor)
    }

    private fun scaleTextIn(view: View, factor: Float) {
        if (view is TextView) {
            val density = resources.displayMetrics.scaledDensity
            val originalSp = originalTextSizes.getOrPut(view) { view.textSize / density }
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, originalSp * factor)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                scaleTextIn(view.getChildAt(index), factor)
            }
        }
    }

    /** A temporary readout so the cell height and the applied size can be read off the screen. */
    private fun updateReadout(available: Int, height: Int, factor: Float) {
        if (previewMode) return
        val density = resources.displayMetrics.density
        val cellDp = (available / density).roundToInt()
        val usedDp = (height / density).roundToInt()
        val shown = (factor * 100).roundToInt() / 100f
        readout.text = "cell ${cellDp}dp used ${usedDp}dp x$shown"
    }

    private fun sizeFactor(): Float = runCatching {
        PreferenceManager2.getInstance(context).smartspaceSizeFactor.firstCached()
    }.getOrDefault(1f)

    override fun setOnLongClickListener(l: OnLongClickListener?) {
        viewPager.setOnLongClickListener(l)
    }

    private fun onSmartspaceTargetsUpdate(targets: List<SmartspaceTarget>) {
        if (adapter.count > 1 && scrollState != ViewPager.SCROLL_STATE_IDLE) {
            pendingTargets = targets
            return
        }

        // Cards are inflated while the targets are bound, so the scale is applied once the
        // binding for this update has run.
        if (appliedFactor > 0f) {
            post { applyTextScale(appliedFactor) }
        }

        val sortedTargets = targets.sortedByDescending { it.score }.toMutableList()
        if (showEveryItem(sortedTargets)) {
            bindItemRow(sortedTargets)
            return
        }
        viewPager.isVisible = true
        indicator.isVisible = true
        itemRow.isVisible = false

        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val currentItem = viewPager.currentItem
        val index = if (isRtl) adapter.count - currentItem else currentItem
        if (isRtl) {
            sortedTargets.reverse()
        }

        val oldCard = adapter.getCardAtPosition(currentItem)
        adapter.setTargets(sortedTargets)
        val count = adapter.count
        if (isRtl) {
            viewPager.setCurrentItem((count - index).coerceIn(0 until count), false)
        }
        indicator.setNumPages(targets.size)
        oldCard?.let { animateSmartspaceUpdate(it) }
        adapter.notifyDataSetChanged()
    }

    /** Every item the strip has, side by side, instead of one card at a time. */
    private fun showEveryItem(targets: List<SmartspaceTarget>): Boolean {
        if (targets.size < 2) return false
        return runCatching {
            PreferenceManager2.getInstance(context).smartspaceShowAllItems.firstCached()
        }.getOrDefault(false)
    }

    /**
     * Fills the row with one entry per item: its icon and its text. Each entry takes an equal
     * share of the width, so a long entry is shortened instead of pushing the others out.
     */
    private fun bindItemRow(targets: List<SmartspaceTarget>) {
        viewPager.isVisible = false
        indicator.isVisible = false
        itemRow.isVisible = true
        itemRow.removeAllViews()

        val textColor = Themes.getAttrColor(context, R.attr.workspaceTextColor)
        val iconSize = (resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_icon_size) *
            (if (appliedFactor > 0f) appliedFactor else 1f)).roundToInt()
        val gap = (14 * resources.displayMetrics.density).roundToInt()

        for (target in targets) {
            val action = target.headerAction ?: target.baseAction ?: continue
            val headline = action.title?.takeIf { it.isNotBlank() }
                ?: action.subtitle?.takeIf { it.isNotBlank() }
                ?: continue
            val extra = target.baseAction?.subtitle
            val text = if (target.headerAction != null && !extra.isNullOrBlank() &&
                extra.toString() != headline.toString()
            ) {
                headline.toString() + " \u00b7 " + extra
            } else {
                headline.toString()
            }

            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, gap, 0)
            }
            BcSmartSpaceUtil.getIconDrawable(action.icon, context)?.let { drawable ->
                val icon = ImageView(context)
                icon.setImageDrawable(drawable)
                item.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
            }
            val label = DoubleShadowTextView(context)
            label.text = text
            label.setTextColor(textColor)
            label.textSize = 14f
            label.maxLines = 1
            label.ellipsize = TextUtils.TruncateAt.END
            item.addView(
                label,
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    marginStart = if (item.childCount > 0) gap / 2 else 0
                },
            )
            BcSmartSpaceUtil.setOnClickListener(item, action, null, "BcSmartspaceView")
            itemRow.addView(item, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun animateSmartspaceUpdate(oldCard: BcSmartspaceCard) {
        if (runningAnimation != null || oldCard.parent != null) return

        val animParent = viewPager.parent as ViewGroup
        oldCard.measure(makeMeasureSpec(viewPager.width, EXACTLY), makeMeasureSpec(viewPager.height, EXACTLY))
        oldCard.layout(viewPager.left, viewPager.top, viewPager.right, viewPager.bottom)
        val shift = resources.getDimension(R.dimen.enhanced_smartspace_dismiss_margin)
        val animator = AnimatorSet()
        animator.play(
            ObjectAnimator.ofFloat(
                oldCard,
                View.TRANSLATION_Y,
                0f,
                (-height).toFloat() - shift,
            ),
        )
        animator.play(ObjectAnimator.ofFloat(oldCard, View.ALPHA, 1f, 0f))
        animator.play(
            ObjectAnimator.ofFloat(
                viewPager,
                View.TRANSLATION_Y,
                height.toFloat() + shift,
                0f,
            ),
        )
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) {
                animParent.overlay.add(oldCard)
            }

            override fun onAnimationEnd(animation: Animator) {
                animParent.overlay.remove(oldCard)
                runningAnimation = null
            }
        })
        runningAnimation = animator
        animator.start()
    }

    companion object {
        /** Height the strip's text needs at the design size, in dp. */
        private const val SIZE_BASE_DP = 48f
        private const val MIN_SIZE_FACTOR = 0.6f
        private const val MAX_SIZE_FACTOR = 2f
    }
}
