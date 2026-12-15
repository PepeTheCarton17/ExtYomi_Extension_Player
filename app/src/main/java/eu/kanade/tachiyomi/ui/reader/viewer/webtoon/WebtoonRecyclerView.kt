package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnEnd
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import eu.kanade.tachiyomi.ui.reader.viewer.GestureDetectorWithLongTap
import kotlin.math.abs

/**
 * Implementation of a [RecyclerView] used by the webtoon reader.
 */
class WebtoonRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : RecyclerView(context, attrs, defStyle) {

    private var isZooming = false
    private var atLastPosition = false
    private var atFirstPosition = false
    private var halfWidth = 0
    private var halfHeight = 0
    var originalHeight = 0
        private set
    private var heightSet = false
    private var firstVisibleItemPosition = 0
    private var lastVisibleItemPosition = 0
    private var currentScale = DEFAULT_RATE

    // Zoom pan and the sub-pixel auto-scroll shift are kept apart. Both end up in translationY,
    // but auto-scroll must never overwrite the pan/offset needed while zoomed (which used to
    // leave a solid black band at the top when zoomed out or while auto-scrolling).
    private var zoomOffsetX = 0f
    private var zoomOffsetY = 0f
    private var autoScrollOffset = 0f

    var zoomOutDisabled = false
        set(value) {
            field = value
            if (value && currentScale < DEFAULT_RATE) {
                zoom(currentScale, DEFAULT_RATE, zoomOffsetX, 0f, zoomOffsetY, 0f)
            }
        }
    private val minRate
        get() = if (zoomOutDisabled) DEFAULT_RATE else MIN_RATE

    private val listener = GestureListener()
    private val detector = Detector()

    var doubleTapZoom = true

    var tapListener: ((MotionEvent) -> Unit)? = null
    var longTapListener: ((MotionEvent) -> Boolean)? = null

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = MeasureSpec.getSize(heightSpec)
        halfWidth = width / 2
        halfHeight = height / 2
        if ((!heightSet || currentScale == DEFAULT_RATE) && height > 0) {
            originalHeight = height
            heightSet = true
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    /**
     * Called by the frame when the viewport changes (rotation, fullscreen/system bar changes).
     * `originalHeight` must follow the real viewport instead of the artificial taller layout used
     * while zoomed out, otherwise the zoom offset would leave a black band at the top or bottom.
     */
    fun onViewportSizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        halfWidth = width / 2
        originalHeight = height
        heightSet = true
        if (currentScale != DEFAULT_RATE) {
            setScaleRate(currentScale)
            zoomOffsetX = getPositionX(zoomOffsetX)
            zoomOffsetY = getPositionY(zoomOffsetY)
            applyTranslation()
        } else {
            halfHeight = height / 2
            val lpHeight = layoutParams?.height ?: 0
            if (lpHeight > 0 && lpHeight != height) {
                layoutParams.height = height
                requestLayout()
            }
            applyTranslation()
        }
    }

    /** Applies the fractional auto-scroll offset without touching the current zoom pan. */
    fun setAutoScrollOffset(offset: Float) {
        autoScrollOffset = offset
        applyTranslation()
    }

    private fun applyTranslation() {
        translationX = zoomOffsetX
        translationY = zoomOffsetY + autoScrollOffset
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        detector.onTouchEvent(e)
        return super.onTouchEvent(e)
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        val layoutManager = layoutManager
        lastVisibleItemPosition =
            (layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition()
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        val layoutManager = layoutManager
        val visibleItemCount = layoutManager?.childCount ?: 0
        val totalItemCount = layoutManager?.itemCount ?: 0
        atLastPosition = visibleItemCount > 0 && lastVisibleItemPosition == totalItemCount - 1
        atFirstPosition = firstVisibleItemPosition == 0
    }

    private fun getPositionX(positionX: Float): Float {
        if (currentScale < 1) {
            return 0f
        }
        val maxPositionX = halfWidth * (currentScale - 1)
        return positionX.coerceIn(-maxPositionX, maxPositionX)
    }

    private fun getPositionY(positionY: Float): Float {
        if (currentScale < 1) {
            return (originalHeight / 2 - halfHeight).toFloat()
        }
        val maxPositionY = halfHeight * (currentScale - 1)
        return positionY.coerceIn(-maxPositionY, maxPositionY)
    }

    private fun zoom(
        fromRate: Float,
        toRate: Float,
        fromX: Float,
        toX: Float,
        fromY: Float,
        toY: Float,
    ) {
        isZooming = true
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.addUpdateListener { animation ->
            val fraction = animation.animatedValue as Float
            currentScale = fromRate + (toRate - fromRate) * fraction
            setScaleRate(currentScale)
            val targetX = fromX + (toX - fromX) * fraction
            val targetY = fromY + (toY - fromY) * fraction
            zoomOffsetX = getPositionX(targetX)
            zoomOffsetY = getPositionY(targetY)
            applyTranslation()
        }
        animator.duration = ANIMATOR_DURATION_TIME.toLong()
        animator.interpolator = DecelerateInterpolator()
        animator.start()
        animator.doOnEnd {
            isZooming = false
            currentScale = toRate
            setScaleRate(currentScale)
            zoomOffsetX = getPositionX(toX)
            zoomOffsetY = getPositionY(toY)
            applyTranslation()
        }
    }

    fun zoomFling(velocityX: Int, velocityY: Int): Boolean {
        if (currentScale <= 1f) return false

        val distanceTimeFactor = 0.4f
        val animatorSet = AnimatorSet()

        if (velocityX != 0) {
            val dx = distanceTimeFactor * velocityX / 2
            val newX = getPositionX(zoomOffsetX + dx)
            val translationXAnimator = ValueAnimator.ofFloat(zoomOffsetX, newX)
            translationXAnimator.addUpdateListener { animation ->
                zoomOffsetX = getPositionX(
                    animation.animatedValue as Float,
                )
                applyTranslation()
            }
            animatorSet.play(translationXAnimator)
        }
        if (velocityY != 0 && (atFirstPosition || atLastPosition)) {
            val dy = distanceTimeFactor * velocityY / 2
            val newY = getPositionY(zoomOffsetY + dy)
            val translationYAnimator = ValueAnimator.ofFloat(zoomOffsetY, newY)
            translationYAnimator.addUpdateListener { animation ->
                zoomOffsetY = getPositionY(
                    animation.animatedValue as Float,
                )
                applyTranslation()
            }
            animatorSet.play(translationYAnimator)
        }

        animatorSet.duration = 400
        animatorSet.interpolator = DecelerateInterpolator()
        animatorSet.start()

        return true
    }

    private fun zoomScrollBy(dx: Int, dy: Int) {
        if (dx != 0) {
            zoomOffsetX = getPositionX(zoomOffsetX + dx)
        }
        if (dy != 0) {
            zoomOffsetY = getPositionY(zoomOffsetY + dy)
        }
        if (dx != 0 || dy != 0) {
            applyTranslation()
        }
    }

    private fun setScaleRate(rate: Float) {
        scaleX = rate
        scaleY = rate
        if (originalHeight <= 0) return
        val targetHeight = if (rate < 1f) {
            (originalHeight / rate).toInt()
        } else {
            originalHeight
        }
        if (targetHeight <= 0) return
        halfHeight = targetHeight / 2
        val lp = layoutParams ?: return
        if (lp.height != targetHeight) {
            lp.height = targetHeight
            requestLayout()
        }
    }

    fun onScale(scaleFactor: Float) {
        currentScale *= scaleFactor
        currentScale = currentScale.coerceIn(
            minRate,
            MAX_SCALE_RATE,
        )

        setScaleRate(currentScale)

        if (currentScale != DEFAULT_RATE) {
            zoomOffsetX = getPositionX(zoomOffsetX)
            zoomOffsetY = getPositionY(zoomOffsetY)
        } else {
            zoomOffsetX = 0f
            zoomOffsetY = 0f
        }
        applyTranslation()
    }

    fun onScaleBegin() {
        if (detector.isDoubleTapping) {
            detector.isQuickScaling = true
        }
    }

    fun onScaleEnd() {
        if (scaleX < minRate) {
            zoom(currentScale, minRate, zoomOffsetX, 0f, zoomOffsetY, 0f)
        }
    }

    inner class GestureListener : GestureDetectorWithLongTap.Listener() {

        override fun onSingleTapConfirmed(ev: MotionEvent): Boolean {
            tapListener?.invoke(ev)
            return false
        }

        override fun onDoubleTap(ev: MotionEvent): Boolean {
            detector.isDoubleTapping = true
            return false
        }

        fun onDoubleTapConfirmed(ev: MotionEvent) {
            if (!isZooming && doubleTapZoom) {
                if (currentScale != DEFAULT_RATE) {
                    zoom(currentScale, DEFAULT_RATE, zoomOffsetX, 0f, zoomOffsetY, 0f)
                } else {
                    val toScale = 2f
                    val toX = (halfWidth - ev.x) * (toScale - 1)
                    val toY = (halfHeight - ev.y) * (toScale - 1)
                    zoom(DEFAULT_RATE, toScale, 0f, toX, 0f, toY)
                }
            }
        }

        override fun onLongTapConfirmed(ev: MotionEvent) {
            if (longTapListener?.invoke(ev) == true) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    inner class Detector : GestureDetectorWithLongTap(context, listener) {

        private var scrollPointerId = 0
        private var downX = 0
        private var downY = 0
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var isZoomDragging = false
        var isDoubleTapping = false
        var isQuickScaling = false

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val action = ev.actionMasked
            val actionIndex = ev.actionIndex

            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    scrollPointerId = ev.getPointerId(0)
                    downX = (ev.x + 0.5f).toInt()
                    downY = (ev.y + 0.5f).toInt()
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    scrollPointerId = ev.getPointerId(actionIndex)
                    downX = (ev.getX(actionIndex) + 0.5f).toInt()
                    downY = (ev.getY(actionIndex) + 0.5f).toInt()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isDoubleTapping && isQuickScaling) {
                        return true
                    }

                    val index = ev.findPointerIndex(scrollPointerId)
                    if (index < 0) {
                        return false
                    }

                    val x = (ev.getX(index) + 0.5f).toInt()
                    val y = (ev.getY(index) + 0.5f).toInt()
                    var dx = x - downX
                    var dy = if (atFirstPosition || atLastPosition) y - downY else 0

                    if (!isZoomDragging && currentScale > 1f) {
                        var startScroll = false

                        if (abs(dx) > touchSlop) {
                            if (dx < 0) {
                                dx += touchSlop
                            } else {
                                dx -= touchSlop
                            }
                            startScroll = true
                        }
                        if (abs(dy) > touchSlop) {
                            if (dy < 0) {
                                dy += touchSlop
                            } else {
                                dy -= touchSlop
                            }
                            startScroll = true
                        }

                        if (startScroll) {
                            isZoomDragging = true
                        }
                    }

                    if (isZoomDragging) {
                        zoomScrollBy(dx, dy)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (isDoubleTapping && !isQuickScaling) {
                        listener.onDoubleTapConfirmed(ev)
                    }
                    isZoomDragging = false
                    isDoubleTapping = false
                    isQuickScaling = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    isZoomDragging = false
                    isDoubleTapping = false
                    isQuickScaling = false
                }
            }
            return super.onTouchEvent(ev)
        }
    }
}

private const val ANIMATOR_DURATION_TIME = 200
private const val MIN_RATE = 0.5f
private const val DEFAULT_RATE = 1f
private const val MAX_SCALE_RATE = 3f
