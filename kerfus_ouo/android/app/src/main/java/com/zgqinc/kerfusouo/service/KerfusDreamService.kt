package com.zgqinc.kerfusouo.service

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.MotionEvent
import android.view.View
import com.zgqinc.kerfusouo.KerfusApp
import com.zgqinc.kerfusouo.data.KerfusPoseRepository
import com.zgqinc.kerfusouo.domain.FacePhysicsEngine
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.RemoteAction
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Native AOSP charging/dock screensaver (DreamService) reusing the shared KerfusRuntime.
 * Uses a lightweight Canvas View directly to avoid Compose ViewTreeLifecycleOwner pitfalls inside DreamService.
 */
class KerfusDreamService : DreamService() {
    private var dreamScope: CoroutineScope? = null
    private var dreamView: DreamFaceView? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = false

        val runtime = (application as KerfusApp).runtime
        runtime.ensureInitialized()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        dreamScope = scope

        val view = DreamFaceView(this, runtime)
        dreamView = view
        setContentView(view)

        scope.launch {
            runtime.remoteActions.collect { action ->
                view.applyRemoteAction(action)
            }
        }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        dreamView?.setRunning(true)
    }

    override fun onDreamingStopped() {
        dreamView?.setRunning(false)
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        dreamView?.setRunning(false)
        dreamScope?.cancel()
        dreamScope = null
        dreamView = null
        super.onDetachedFromWindow()
    }

    private class DreamFaceView(
        private val service: KerfusDreamService,
        private val runtime: com.zgqinc.kerfusouo.core.KerfusRuntime,
    ) : View(service) {
        private val engine = FacePhysicsEngine()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val tmpRect = RectF()
        private val tmpPath = Path()
        private val clipCircle = Path()
        private val nosePath = KerfusPoseRepository.parseSvgPath(
            "M959.4 672.3C988.9 672.3 1001.2 683 1001.2 698.2C1001.2 714 983.1 728.7 959.4 728.7C935.7 728.7 917.6 714 917.6 698.2C917.6 683 929.9 672.3 959.4 672.3Z"
        )
        private val callbacks = object : FacePhysicsEngine.Callbacks {
            override fun onExpressionChanged(expr: Expression, notify: Boolean) = Unit
            override fun onMoodChanged(newMood: Int) = Unit
            override fun onHaptic(durationMs: Int) = Unit
            override fun onEyePoked() = Unit
        }
        private var running = false
        private var lastMs = 0L

        fun setRunning(active: Boolean) {
            running = active
            lastMs = SystemClock.uptimeMillis()
            if (active) postInvalidateOnAnimation()
        }

        fun applyRemoteAction(action: RemoteAction) {
            val poses = runtime.poses.value
            val settings = runtime.settings.value
            when (action) {
                is RemoteAction.SetExpr -> engine.setExpression(action.expr, poses, settings, callbacks, action.holdSec)
                RemoteAction.Blink -> engine.onTapBackground()
                RemoteAction.Dizzy -> engine.setExpression(Expression.DIZZY, poses, settings, callbacks, 4.2f)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_DOWN) {
                // Any tap wakes the screensaver back to the device lock/home screen.
                service.finish()
                return true
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastMs == 0L) 0.016f else ((now - lastMs) / 1000f).coerceIn(0.004f, 0.05f)
            lastMs = now

            val settings = runtime.settings.value
            val poses = runtime.poses.value
            val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val palette = if (settings.themeId == KerfusThemeConfig.DYNAMIC_ID && KerfusThemeConfig.isDynamicSupported) {
                KerfusThemeConfig.resolveDynamic(context, isDark, oledBlack = true)
            } else {
                KerfusThemeConfig.resolveFixed(settings.themeId).copy(bg = 0xFF000000.toInt(), isLight = false)
            }

            engine.tick(dt, !running, poses, settings, callbacks)

            // Gentle OLED burn-in drift (±12px over ~60s)
            val driftX = (sin(now / 19000.0) * 12.0).toFloat()
            val driftY = (sin(now / 27000.0) * 10.0).toFloat()

            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val scale = min((w * 0.90f) / 1920f, (h * 0.90f) / 1080f)
            val ox = (w - 1920f * scale) * 0.5f + driftX
            val oy = (h - 1080f * scale) * 0.5f + driftY

            canvas.drawColor(palette.bg)
            canvas.save()
            canvas.translate(ox, oy)
            canvas.scale(scale, scale)

            val expr = engine.expr
            val clip = if (expr != Expression.IDLE && expr != Expression.DIZZY) poses?.clips?.get(expr.id) else null
            if (expr == Expression.DIZZY && poses != null && !poses.dizzySpiralPath.isEmpty) {
                val fg = palette.fg
                val angL = -engine.dizzyTime * 270f
                strokePaint.color = fg
                strokePaint.strokeWidth = 74.51f
                canvas.save(); canvas.translate(751.8f, 130.16f); canvas.rotate(-10.02f); canvas.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint); canvas.restore()
                canvas.save(); canvas.translate(1168.2f, 130.16f); canvas.rotate(10.02f); canvas.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint); canvas.restore()
                for ((cx, ang) in arrayOf(527.63f to angL, 1392.37f to angL + 180f)) {
                    canvas.save()
                    clipCircle.reset(); clipCircle.addCircle(cx, 540f, 287.42f, Path.Direction.CW)
                    canvas.clipPath(clipCircle)
                    fillPaint.color = fg; canvas.drawRect(cx - 295f, 245f, cx + 295f, 835f, fillPaint)
                    canvas.translate(cx, 540f); canvas.rotate(ang)
                    strokePaint.color = palette.bg; strokePaint.strokeWidth = 58.77f
                    canvas.drawPath(poses.dizzySpiralPath, strokePaint)
                    canvas.restore()
                }
                fillPaint.color = fg; canvas.drawPath(nosePath, fillPaint)
            } else if (clip != null) {
                val raw = (max(0f, engine.clipTime) * clip.fps).toInt()
                val ti = if (expr == Expression.SLEEP) raw % clip.timeline.size else min(clip.timeline.size - 1, raw)
                for (ly in clip.frames[clip.timeline[ti]]) {
                    val col = if (ly.isPrimaryWhite) palette.fg else ly.fillColor
                    val alpha = (ly.alpha * 255f).roundToInt().coerceIn(0, 255)
                    fillPaint.color = (alpha shl 24) or (col and 0xFFFFFF)
                    if (ly.isCircle) canvas.drawCircle(ly.cx, ly.cy, ly.r, fillPaint) else ly.path?.let { canvas.drawPath(it, fillPaint) }
                }
            } else {
                // Idle resting face with natural blink
                val blink = if (engine.blinkPhase > 0f) {
                    if (engine.blinkPhase < 0.5f) engine.blinkPhase * 2f else (1f - engine.blinkPhase) * 2f
                } else 0f
                val sy = max(0.16f, (1f - blink * 0.84f) * engine.eyeScaleY)
                val sx = 1f + blink * 0.14f
                strokePaint.color = palette.fg; strokePaint.strokeWidth = 68f
                canvas.drawLine(752f - 39.4f, 129f, 752f + 39.4f, 129f, strokePaint)
                canvas.drawLine(1166f - 39.4f, 129f, 1166f + 39.4f, 129f, strokePaint)
                fillPaint.color = palette.fg
                for (cx in floatArrayOf(522f, 1390f)) {
                    val ow = 584f * sx; val oh = 584f * sy
                    val hs = max(0f, 1f - blink * 1.45f)
                    val iw = 404f * hs * sx; val ih = 404f * hs * sy
                    tmpPath.reset(); tmpPath.fillType = Path.FillType.EVEN_ODD
                    tmpRect.set(cx - ow * 0.5f, 540f - oh * 0.5f, cx + ow * 0.5f, 540f + oh * 0.5f)
                    tmpPath.addRoundRect(tmpRect, min(ow * 0.5f, oh * 0.5f), min(ow * 0.5f, oh * 0.5f), Path.Direction.CW)
                    if (iw > 1f && ih > 1f) {
                        tmpRect.set(cx - iw * 0.5f, 540f - ih * 0.5f, cx + iw * 0.5f, 540f + ih * 0.5f)
                        tmpPath.addRoundRect(tmpRect, min(iw * 0.5f, ih * 0.5f), min(iw * 0.5f, ih * 0.5f), Path.Direction.CW)
                    }
                    canvas.drawPath(tmpPath, fillPaint)
                }
                canvas.drawPath(nosePath, fillPaint)
                strokePaint.strokeWidth = 30f
                tmpPath.reset()
                tmpRect.set(841.5f, 711f, 959.5f, 829f); tmpPath.addArc(tmpRect, 180f, -180f)
                tmpRect.set(959.5f, 711f, 1077.5f, 829f); tmpPath.arcTo(tmpRect, 180f, -180f, false)
                canvas.drawPath(tmpPath, strokePaint)
                strokePaint.strokeWidth = 23.5f
                canvas.drawLine(161.1f, 783.1f, 230.9f, 783.1f, strokePaint)
                canvas.drawLine(161.3f, 872.2f, 230.7f, 854.8f, strokePaint)
                canvas.drawLine(1687.3f, 783.1f, 1757.3f, 783.1f, strokePaint)
                canvas.drawLine(1687.6f, 854.8f, 1756.9f, 872.2f, strokePaint)
            }
            canvas.restore()

            if (running) postInvalidateOnAnimation()
        }
    }
}
