package br.com.vegas.independente

import android.animation.ValueAnimator
import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Subtle, decorative Vegas lights and bubbles for the intro screen. */
class VegasIntroLightsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Bubble(
        val x: Float,
        val y: Float,
        val radius: Float,
        val drift: Float,
        val phase: Float,
        val speed: Float,
        val glowPaint: Paint,
        val ringPaint: Paint,
        val highlightPaint: Paint
    )

    private val colors = intArrayOf(
        context.getColor(R.color.petrol),
        context.getColor(R.color.coral),
        context.getColor(R.color.petrol_dark)
    )
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbles = Array(16) { index ->
        val radius = 9f + ((index * 17) % 19)
        val color = colors[index % colors.size]
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, radius * 2.4f,
                intArrayOf(Color.argb(48, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            this.color = Color.argb(78, Color.red(color), Color.green(color), Color.blue(color))
        }
        val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(92, 255, 255, 255)
            style = Paint.Style.FILL
        }
        Bubble(
            x = ((index * 37) % 97) / 100f,
            y = ((index * 53 + 13) % 101) / 100f,
            radius = radius,
            drift = 7f + (index % 5) * 3f,
            phase = index * 0.71f,
            speed = 0.35f + (index % 6) * 0.09f,
            glowPaint = glow,
            ringPaint = ring,
            highlightPaint = highlight
        )
    }

    private var progress = 0f
    private var animator: ValueAnimator? = null
    private var observer: ContentObserver? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerMotionObserver()
        updateAnimationState()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        unregisterMotionObserver()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimationState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateAnimationState()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Soft, slow light pools keep the original sand/petrol/coral palette.
        drawLight(canvas, w * (0.16f + 0.06f * sin(progress * 2f * PI).toFloat()), h * 0.20f,
            w * 0.38f, Color.argb(17, 18, 63, 73), Color.argb(0, 18, 63, 73))
        drawLight(canvas, w * (0.83f - 0.05f * cos(progress * 2f * PI).toFloat()), h * 0.72f,
            w * 0.34f, Color.argb(15, 217, 100, 84), Color.argb(0, 217, 100, 84))
        drawLight(canvas, w * 0.52f, h * (0.48f + 0.035f * sin(progress * 2f * PI + 1f).toFloat()),
            w * 0.42f, Color.argb(11, 12, 48, 56), Color.argb(0, 12, 48, 56))

        bubbles.forEach { bubble ->
            val phase = (progress * bubble.speed + bubble.phase / (2f * PI).toFloat()) * (2f * PI).toFloat()
            val x = bubble.x * w + sin(phase).toFloat() * bubble.drift
            val travel = (progress * bubble.speed + bubble.y + 1f) % 1f
            val y = h * (1f - travel) + cos(phase * 0.7f).toFloat() * bubble.drift
            val radius = bubble.radius * resources.displayMetrics.density.coerceAtMost(1.5f)

            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, radius * 2.4f, bubble.glowPaint)
            canvas.drawCircle(0f, 0f, radius, bubble.ringPaint)
            canvas.drawCircle(-radius * 0.28f, -radius * 0.32f, radius * 0.12f, bubble.highlightPaint)
            canvas.restore()
        }
    }

    private fun drawLight(canvas: Canvas, x: Float, y: Float, radius: Float, inner: Int, outer: Int) {
        lightPaint.shader = RadialGradient(x, y, radius, intArrayOf(inner, outer), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, lightPaint)
        lightPaint.shader = null
    }

    private fun updateAnimationState() {
        val shouldAnimate = isAttachedToWindow && isShown && windowVisibility == VISIBLE && !motionIsReduced()
        if (shouldAnimate) startAnimation() else stopAnimation()
    }

    private fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 28_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    private fun motionIsReduced(): Boolean {
        return try {
            val resolver = context.contentResolver
            val animatorScale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            val transitionScale = Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
            animatorScale <= 0f || transitionScale <= 0f ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled())
        } catch (_: Exception) {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()
        }
    }

    private fun registerMotionObserver() {
        if (observer != null) return
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                updateAnimationState()
            }
        }
        observer = contentObserver
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, contentObserver
        )
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.TRANSITION_ANIMATION_SCALE), false, contentObserver
        )
    }

    private fun unregisterMotionObserver() {
        observer?.let { context.contentResolver.unregisterContentObserver(it) }
        observer = null
    }
}
