package com.nur.inkdraw

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class DrawService : AccessibilityService() {

    companion object {
        var instance: DrawService? = null
    }

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private var bar: LinearLayout? = null
    private var frame: FrameView? = null
    private var vHandle: TextView? = null
    private var vPlay: TextView? = null
    private var vFrame: TextView? = null
    private var vClose: TextView? = null
    private var vProg: TextView? = null
    private var vStop: TextView? = null

    private var drawing = false
    private var idx = 0
    private var batchStart = 0
    private var fails = 0
    private var scl = 1f
    private var ox = 0f
    private var oy = 0f
    private var sw = 1080
    private var sh = 1920

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopDrawing()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopDrawing()
        removeOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    // ভলিউম ডাউন চাপলে ড্রয়িং থামবে
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (drawing && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.action == KeyEvent.ACTION_DOWN) stopDrawing()
            return true
        }
        return false
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            Pair(m.widthPixels, m.heightPixels)
        }
    }

    // ---------------- ওভারলে ----------------
    fun showOverlay() {
        if (Shared.strokes.isEmpty()) {
            toast("আগে অ্যাপে ছবি প্রসেস করুন")
            return
        }
        removeOverlay()
        val (w, hh) = screenSize()
        sw = w
        sh = hh
        if (Shared.fw == 0) {
            val aspect = Shared.gridH.toFloat() / Shared.gridW
            var fw = (sw * 0.8f).toInt()
            var fh = (fw * aspect).toInt()
            if (fh > sh * 0.7f) {
                fh = (sh * 0.7f).toInt()
                fw = (fh / aspect).toInt()
            }
            Shared.fw = fw
            Shared.fh = fh
            Shared.fx = (sw - fw) / 2
            Shared.fy = (sh - fh) / 2
        }
        buildBar()
        addFrame()
    }

    fun removeOverlay() {
        removeFrame()
        bar?.let {
            try { wm.removeView(it) } catch (e: Exception) {}
        }
        bar = null
    }

    private fun addFrame() {
        if (frame != null) return
        val lp = WindowManager.LayoutParams(
            Shared.fw, Shared.fh,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = Shared.fx
        lp.y = Shared.fy
        val v = FrameView(this, wm, lp)
        wm.addView(v, lp)
        frame = v
    }

    private fun saveFrame() {
        val f = frame ?: return
        val loc = IntArray(2)
        f.getLocationOnScreen(loc)
        Shared.offX = loc[0] - f.lp.x
        Shared.offY = loc[1] - f.lp.y
    }

    private fun removeFrame() {
        frame?.let {
            saveFrame()
            try { wm.removeView(it) } catch (e: Exception) {}
        }
        frame = null
    }

    private fun tv(t: String, sp: Float = 22f): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = sp
        v.setTextColor(0xFFFFFFFF.toInt())
        v.gravity = Gravity.CENTER
        v.setPadding(dp(10), dp(6), dp(10), dp(6))
        return v
    }

    private fun buildBar() {
        val ll = LinearLayout(this)
        ll.orientation = LinearLayout.HORIZONTAL
        ll.gravity = Gravity.CENTER_VERTICAL
        val bg = GradientDrawable()
        bg.setColor(0xE6222222.toInt())
        bg.cornerRadius = dp(28).toFloat()
        ll.background = bg
        ll.setPadding(dp(6), dp(2), dp(6), dp(2))

        val handle = tv("☰")
        val play = tv("▶")
        val fr = tv("▣")
        val close = tv("✕")
        val prog = tv("0%", 15f)
        val stop = tv("■")
        prog.visibility = View.GONE
        stop.visibility = View.GONE
        ll.addView(handle); ll.addView(play); ll.addView(fr); ll.addView(close)
        ll.addView(prog); ll.addView(stop)
        vHandle = handle; vPlay = play; vFrame = fr; vClose = close; vProg = prog; vStop = stop

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(8)
        lp.y = dp(120)

        handle.setOnTouchListener(object : View.OnTouchListener {
            var dx = 0f
            var dy = 0f
            var sx = 0
            var sy = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = sx + (e.rawX - dx).toInt()
                        lp.y = sy + (e.rawY - dy).toInt()
                        try { wm.updateViewLayout(ll, lp) } catch (ex: Exception) {}
                    }
                }
                return true
            }
        })
        play.setOnClickListener { startDrawing() }
        fr.setOnClickListener { if (frame != null) removeFrame() else addFrame() }
        close.setOnClickListener { removeOverlay() }
        stop.setOnClickListener { stopDrawing() }

        wm.addView(ll, lp)
        bar = ll
    }

    private fun setDrawingUi(on: Boolean) {
        val g = if (on) View.GONE else View.VISIBLE
        val s = if (on) View.VISIBLE else View.GONE
        vHandle?.visibility = g
        vPlay?.visibility = g
        vFrame?.visibility = g
        vClose?.visibility = g
        vProg?.visibility = s
        vStop?.visibility = s
        vProg?.text = "0%"
    }

    // ---------------- ড্রয়িং ----------------
    private fun startDrawing() {
        if (drawing) return
        if (Shared.strokes.isEmpty()) {
            toast("আগে অ্যাপে ছবি প্রসেস করুন")
            return
        }
        if (frame == null) addFrame()   // অবস্থান জানার জন্য
        ui.postDelayed({ beginAfterFrame() }, 150)
    }

    private fun beginAfterFrame() {
        saveFrame()
        val (w, hh) = screenSize()
        sw = w
        sh = hh
        val rl = (Shared.fx + Shared.offX).toFloat()
        val rt = (Shared.fy + Shared.offY).toFloat()
        scl = min(Shared.fw.toFloat() / Shared.gridW, Shared.fh.toFloat() / Shared.gridH)
        ox = rl + (Shared.fw - Shared.gridW * scl) / 2f
        oy = rt + (Shared.fh - Shared.gridH * scl) / 2f
        removeFrame()
        setDrawingUi(true)
        drawing = true
        idx = 0
        fails = 0
        ui.postDelayed({ nextBatch() }, 800)
    }

    private fun finishDrawing(msg: String) {
        drawing = false
        ui.removeCallbacksAndMessages(null)
        setDrawingUi(false)
        if (bar != null) addFrame()
        toast(msg)
    }

    fun stopDrawing() {
        if (!drawing) return
        finishDrawing("থামানো হয়েছে")
    }

    private fun nextBatch() {
        if (!drawing) return
        val total = Shared.strokes.size
        if (idx >= total) {
            finishDrawing("ড্রয়িং শেষ ✔")
            return
        }
        vProg?.text = "${idx * 100 / total}%"
        batchStart = idx
        try {
            val maxS = min(GestureDescription.getMaxStrokeCount(), 10)
            val maxDur = min(GestureDescription.getMaxGestureDuration(), 4000L)
            val msPerPx = 6.0 * 0.04.pow(Shared.speed / 100.0)
            val b = GestureDescription.Builder()
            var t = 0L
            var n = 0
            while (idx < total && n < maxS) {
                val pts = Shared.strokes[idx]
                val cnt = pts.size / 2
                val p = Path()
                var len = 0f
                var px = 0f
                var py = 0f
                for (k in 0 until cnt) {
                    val x = (ox + pts[2 * k] * scl).coerceIn(0f, sw - 1f)
                    val y = (oy + pts[2 * k + 1] * scl).coerceIn(0f, sh - 1f)
                    if (k == 0) p.moveTo(x, y) else { p.lineTo(x, y); len += hypot(x - px, y - py) }
                    px = x
                    py = y
                }
                if (len < 1f) {
                    p.lineTo(if (px < sw - 2f) px + 1f else px - 1f, py)
                    len = 1f
                }
                val d = max(10L, (len * msPerPx).toLong()).coerceAtMost(maxDur)
                if (n > 0 && t + d > maxDur) break
                b.addStroke(GestureDescription.StrokeDescription(p, t, d))
                t += d + 8
                n++
                idx++
            }
            val ok = dispatchGesture(b.build(), object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    fails = 0
                    if (drawing) ui.postDelayed({ nextBatch() }, 12)
                }

                override fun onCancelled(g: GestureDescription?) {
                    if (!drawing) return
                    fails++
                    if (fails > 5) {
                        finishDrawing("গেসচার বারবার বাতিল হচ্ছে — থামানো হলো")
                    } else {
                        idx = batchStart
                        ui.postDelayed({ nextBatch() }, 150)
                    }
                }
            }, null)
            if (!ok) finishDrawing("গেসচার পাঠানো যায়নি")
        } catch (e: Exception) {
            finishDrawing("ত্রুটি: ${e.message}")
        }
    }
}

/** টেনে সরানো ও কোণা ধরে ছোট-বড় করা যায় এমন ফ্রেম */
class FrameView(ctx: Context, private val wm: WindowManager, val lp: WindowManager.LayoutParams) : View(ctx) {
    private val dens = ctx.resources.displayMetrics.density
    private val hs = 48f * dens
    private val fill = Paint().apply { color = 0x1A00AAFF }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00AAFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f * dens
        pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
    }
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00AAFF.toInt() }
    private val bp = Paint().apply { alpha = 110 }
    private var mode = 0
    private var lx = 0f
    private var ly = 0f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, fill)
        Shared.overlayPreview?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, w, h), bp) }
        canvas.drawRect(2f, 2f, w - 2f, h - 2f, border)
        val tri = Path()
        tri.moveTo(w, h - hs)
        tri.lineTo(w, h)
        tri.lineTo(w - hs, h)
        tri.close()
        canvas.drawPath(tri, hp)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx = e.rawX
                ly = e.rawY
                mode = if (e.x > width - hs && e.y > height - hs) 2 else 1
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - lx
                val dy = e.rawY - ly
                lx = e.rawX
                ly = e.rawY
                if (mode == 1) {
                    lp.x += dx.toInt()
                    lp.y += dy.toInt()
                } else {
                    val aspect = Shared.gridH.toFloat() / Shared.gridW
                    val nw = max(150, lp.width + dx.toInt())
                    lp.width = nw
                    lp.height = (nw * aspect).toInt()
                }
                try { wm.updateViewLayout(this, lp) } catch (ex: Exception) {}
                Shared.fx = lp.x
                Shared.fy = lp.y
                Shared.fw = lp.width
                Shared.fh = lp.height
            }
        }
        return true
    }
}
