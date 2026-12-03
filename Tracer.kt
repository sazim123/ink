package com.nur.inkdraw

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** ছবি -> স্ট্রোকের তালিকা। mode: 0 = শুধু বাইরের রেখা, 1 = শুধু ভরাট (হ্যাচিং), 2 = দুটোই */
object Tracer {
    class Result(val strokes: List<FloatArray>, val w: Int, val h: Int)

    fun trace(src: Bitmap, grid: Int, mode: Int, edgePct: Int, dark: Int): Result {
        val scale = grid.toFloat() / max(src.width, src.height)
        val w = max(8, (src.width * scale).toInt())
        val h = max(8, (src.height * scale).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        c.drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), 0f, 0f, null)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h) {
            val p = px[it]
            (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
        }
        val out = ArrayList<FloatArray>()
        if (mode == 1 || mode == 2) out.addAll(hatch(gray, w, h, dark))
        if (mode == 0 || mode == 2) out.addAll(outline(gray, w, h, edgePct))
        return Result(out, w, h)
    }

    fun preview(r: Result, s: Int, transparent: Boolean): Bitmap {
        val bm = Bitmap.createBitmap(r.w * s, r.h * s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        if (!transparent) c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = if (transparent) 0xFF0066FF.toInt() else Color.BLACK
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.9f
        p.strokeCap = Paint.Cap.ROUND
        for (st in r.strokes) {
            val path = Path()
            path.moveTo(st[0] * s, st[1] * s)
            var i = 2
            while (i < st.size) {
                path.lineTo(st[i] * s, st[i + 1] * s)
                i += 2
            }
            if (st.size == 2) path.lineTo(st[0] * s + 1f, st[1] * s)
            c.drawPath(path, p)
        }
        return bm
    }

    // ---------- ভরাট: অন্ধকার অংশে সমান্তরাল লাইন ----------
    private fun hatch(g: IntArray, w: Int, h: Int, dark: Int): List<FloatArray> {
        val res = ArrayList<FloatArray>()
        val t1 = dark / 2
        for (y in 0 until h) {
            fun ink(x: Int): Boolean {
                val v = g[y * w + x]
                return v < t1 || (v < dark && y % 2 == 0)
            }
            val runs = ArrayList<FloatArray>()
            var x = 0
            while (x < w) {
                if (!ink(x)) { x++; continue }
                val s = x
                var e = x
                var xx = x
                while (xx < w) {
                    if (ink(xx)) { e = xx; xx++ }
                    else if (xx + 1 < w && ink(xx + 1) && xx - e <= 1) xx++
                    else break
                }
                x = e + 1
                val x0 = s + 0.5f
                var x1 = e + 0.5f
                if (e == s) x1 += 0.8f
                runs.add(floatArrayOf(x0, y + 0.5f, x1, y + 0.5f))
            }
            if (y % 2 == 1) {
                runs.reverse()
                for (r in runs) res.add(floatArrayOf(r[2], r[3], r[0], r[1]))
            } else res.addAll(runs)
        }
        return res
    }

    // ---------- বাইরের রেখা: এজ -> চিকন -> চেইন ----------
    private fun outline(g: IntArray, w: Int, h: Int, pct: Int): List<FloatArray> {
        val b = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0
            var n = 0
            for (j in -1..1) for (i in -1..1) {
                val xx = x + i
                val yy = y + j
                if (xx in 0 until w && yy in 0 until h) { s += g[yy * w + xx]; n++ }
            }
            b[y * w + x] = s / n
        }
        val mag = IntArray(w * h)
        var maxM = 1
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = -b[i - w - 1] + b[i - w + 1] - 2 * b[i - 1] + 2 * b[i + 1] - b[i + w - 1] + b[i + w + 1]
            val gy = -b[i - w - 1] - 2 * b[i - w] - b[i - w + 1] + b[i + w - 1] + 2 * b[i + w] + b[i + w + 1]
            val m = abs(gx) + abs(gy)
            mag[i] = m
            if (m > maxM) maxM = m
        }
        val hist = IntArray(maxM + 1)
        for (m in mag) hist[m]++
        val target = w * h * pct / 100
        var acc = 0
        var thr = maxM
        while (thr > 0) {
            acc += hist[thr]
            if (acc >= target) break
            thr--
        }
        thr = max(thr, 40)
        val e = BooleanArray(w * h) { mag[it] >= thr }
        thin(e, w, h)
        return chains(e, w, h)
    }

    private fun thin(b: BooleanArray, w: Int, h: Int) {
        val del = ArrayList<Int>()
        var changed = true
        while (changed) {
            changed = false
            for (step in 0..1) {
                del.clear()
                for (y in 1 until h - 1) for (x in 1 until w - 1) {
                    val i = y * w + x
                    if (!b[i]) continue
                    val p2 = b[i - w]; val p3 = b[i - w + 1]; val p4 = b[i + 1]; val p5 = b[i + w + 1]
                    val p6 = b[i + w]; val p7 = b[i + w - 1]; val p8 = b[i - 1]; val p9 = b[i - w - 1]
                    var n = 0
                    if (p2) n++; if (p3) n++; if (p4) n++; if (p5) n++
                    if (p6) n++; if (p7) n++; if (p8) n++; if (p9) n++
                    if (n < 2 || n > 6) continue
                    var t = 0
                    if (!p2 && p3) t++; if (!p3 && p4) t++; if (!p4 && p5) t++; if (!p5 && p6) t++
                    if (!p6 && p7) t++; if (!p7 && p8) t++; if (!p8 && p9) t++; if (!p9 && p2) t++
                    if (t != 1) continue
                    if (step == 0) {
                        if (p2 && p4 && p6) continue
                        if (p4 && p6 && p8) continue
                    } else {
                        if (p2 && p4 && p8) continue
                        if (p2 && p6 && p8) continue
                    }
                    del.add(i)
                }
                if (del.isNotEmpty()) {
                    changed = true
                    for (i in del) b[i] = false
                }
            }
        }
    }

    private fun chains(e: BooleanArray, w: Int, h: Int): List<FloatArray> {
        val vis = BooleanArray(w * h)
        val dx = intArrayOf(1, 0, -1, 0, 1, -1, -1, 1)
        val dy = intArrayOf(0, 1, 0, -1, 1, 1, -1, -1)

        fun nxt(i: Int): Int {
            val x = i % w
            val y = i / w
            for (k in 0 until 8) {
                val nx = x + dx[k]
                val ny = y + dy[k]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (e[j] && !vis[j]) return j
            }
            return -1
        }

        fun degree(i: Int): Int {
            val x = i % w
            val y = i / w
            var d = 0
            for (k in 0 until 8) {
                val nx = x + dx[k]
                val ny = y + dy[k]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                if (e[ny * w + nx]) d++
            }
            return d
        }

        fun walk(s: Int, l: ArrayList<Int>) {
            var cur = s
            while (true) {
                val n = nxt(cur)
                if (n < 0) break
                vis[n] = true
                l.add(n)
                cur = n
            }
        }

        val result = ArrayList<FloatArray>()
        for (pass in 0..1) {
            for (i in 0 until w * h) {
                if (!e[i] || vis[i]) continue
                if (pass == 0 && degree(i) != 1) continue
                vis[i] = true
                val a = ArrayList<Int>()
                val bb = ArrayList<Int>()
                walk(i, a)
                walk(i, bb)
                val all = ArrayList<Int>()
                all.addAll(bb.reversed())
                all.add(i)
                all.addAll(a)
                if (all.size < 4) continue
                val pts = FloatArray(all.size * 2)
                for (k in all.indices) {
                    pts[2 * k] = (all[k] % w) + 0.5f
                    pts[2 * k + 1] = (all[k] / w) + 0.5f
                }
                result.add(rdp(pts, 0.8f))
            }
        }
        return order(result)
    }

    private fun rdp(p: FloatArray, eps: Float): FloatArray {
        val n = p.size / 2
        if (n < 3) return p
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        val stack = ArrayList<IntArray>()
        stack.add(intArrayOf(0, n - 1))
        while (stack.isNotEmpty()) {
            val seg = stack.removeAt(stack.size - 1)
            val a = seg[0]
            val b = seg[1]
            val ax = p[2 * a]; val ay = p[2 * a + 1]
            val dxx = p[2 * b] - ax; val dyy = p[2 * b + 1] - ay
            val len = hypot(dxx, dyy)
            var md = 0f
            var mi = -1
            for (i in a + 1 until b) {
                val d = if (len < 1e-6f) hypot(p[2 * i] - ax, p[2 * i + 1] - ay)
                else abs(dyy * (p[2 * i] - ax) - dxx * (p[2 * i + 1] - ay)) / len
                if (d > md) { md = d; mi = i }
            }
            if (mi >= 0 && md > eps) {
                keep[mi] = true
                stack.add(intArrayOf(a, mi))
                stack.add(intArrayOf(mi, b))
            }
        }
        var cnt = 0
        for (k in 0 until n) if (keep[k]) cnt++
        val o = FloatArray(cnt * 2)
        var j = 0
        for (k in 0 until n) if (keep[k]) { o[j++] = p[2 * k]; o[j++] = p[2 * k + 1] }
        return o
    }

    private fun reversePts(p: FloatArray): FloatArray {
        val n = p.size / 2
        val o = FloatArray(p.size)
        for (k in 0 until n) {
            o[2 * k] = p[2 * (n - 1 - k)]
            o[2 * k + 1] = p[2 * (n - 1 - k) + 1]
        }
        return o
    }

    /** কলম তোলা কমাতে: সবচেয়ে কাছের স্ট্রোক আগে */
    private fun order(s: List<FloatArray>): List<FloatArray> {
        val n = s.size
        val used = BooleanArray(n)
        val res = ArrayList<FloatArray>(n)
        var cx = 0f
        var cy = 0f
        repeat(n) {
            var best = -1
            var bd = Float.MAX_VALUE
            var rev = false
            for (i in 0 until n) {
                if (used[i]) continue
                val p = s[i]
                val sx = p[0] - cx; val sy = p[1] - cy
                val ex = p[p.size - 2] - cx; val ey = p[p.size - 1] - cy
                val d1 = sx * sx + sy * sy
                val d2 = ex * ex + ey * ey
                if (d1 < bd) { bd = d1; best = i; rev = false }
                if (d2 < bd) { bd = d2; best = i; rev = true }
            }
            used[best] = true
            val p = if (rev) reversePts(s[best]) else s[best]
            res.add(p)
            cx = p[p.size - 2]
            cy = p[p.size - 1]
        }
        return res
    }
}
