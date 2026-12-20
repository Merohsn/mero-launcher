package app.lawnchair.smartspace

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.viewpager.widget.ViewPager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.smartspace.model.SmartspaceTarget
import app.lawnchair.smartspace.provider.SmartspaceProvider
import app.lawnchair.util.repeatOnAttached
import com.android.launcher3.R
import com.android.launcher3.util.Themes
import kotlin.math.abs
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
        val smartspaceHeight =
            context.resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_height)
        if (available <= 0 || availableWidth <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scaleX = 1f
            scaleY = 1f
            return
        }

        // The size setting decides how much of its cell the strip fills. It can never grow past
        // the height the workspace gives it, so a large setting on a short cell shrinks back to
        // the cell instead of spilling over the icons below.
        val room = available.toFloat() / smartspaceHeight.toFloat()
        val scale = min(sizeFactor(), room).coerceAtLeast(0.5f)
        if (abs(scale - 1f) < 0.01f) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scaleX = 1f
            scaleY = 1f
            return
        }

        super.onMeasure(
            makeMeasureSpec((availableWidth / scale).roundToInt(), EXACTLY),
            makeMeasureSpec(smartspaceHeight, EXACTLY),
        )
        scaleX = scale
        scaleY = scale
        pivotX = 0f
        pivotY = smartspaceHeight.toFloat() / 2f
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
        val iconSize = resources.getDimensionPixelSize(R.dimen.enhanced_smartspace_icon_size)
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
}
