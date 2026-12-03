package com.nur.inkdraw

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max

class MainActivity : Activity() {

    private var src: Bitmap? = null
    private lateinit var img: ImageView
    private lateinit var status: TextView
    private lateinit var acc: TextView
    private lateinit var rg: RadioGroup
    private lateinit var r0: RadioButton
    private lateinit var r1: RadioButton
    private lateinit var gridSb: SeekBar
    private lateinit var edgeSb: SeekBar
    private lateinit var darkSb: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(24), dp(16), dp(32))
        val sv = ScrollView(this)
        sv.addView(root)
        setContentView(sv)

        fun text(t: String, sp: Float = 15f, bold: Boolean = false): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = sp
            if (bold) v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
            v.setPadding(0, dp(6), 0, dp(6))
            return v
        }

        fun button(t: String, onClick: () -> Unit): Button {
            val b = Button(this)
            b.text = t
            b.setOnClickListener { onClick() }
            return b
        }

        root.addView(text("InkDraw — অটো ড্রয়িং", 22f, true))
        acc = text("")
        root.addView(acc)
        root.addView(button("১. Accessibility চালু করুন") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("২. ছবি বাছাই করুন") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
        })

        img = ImageView(this)
        img.adjustViewBounds = true
        img.setBackgroundColor(0xFFEEEEEE.toInt())
        root.addView(img, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        root.addView(text("ড্রয়িং-এর ধরন", 15f, true))
        rg = RadioGroup(this)
        r0 = RadioButton(this); r0.text = "শুধু বাইরের রেখা"; r0.id = View.generateViewId()
        r1 = RadioButton(this); r1.text = "শুধু ভরাট (হ্যাচিং)"; r1.id = View.generateViewId()
        val r2 = RadioButton(this); r2.text = "দুটোই"; r2.id = View.generateViewId()
        rg.addView(r0); rg.addView(r1); rg.addView(r2)
        rg.check(r2.id)
        root.addView(rg)

        gridSb = slider(root, "ডিটেইল (বড় = বেশি সময়)", 80, 400, 220, null)
        edgeSb = slider(root, "রেখা সংবেদনশীলতা %", 3, 25, 10, null)
        darkSb = slider(root, "ভরাটের গাঢ়তা সীমা", 60, 220, 140, null)
        slider(root, "আঁকার গতি", 1, 100, Shared.speed) { Shared.speed = it }

        root.addView(button("৩. প্রসেস / প্রিভিউ দেখুন") { process() })
        status = text("")
        root.addView(status)
        root.addView(button("▶ ৪. ভাসমান আইকন চালু করুন") {
            if (Shared.strokes.isEmpty()) {
                toast("আগে ছবি বাছাই করে প্রসেস করুন")
            } else {
                val s = DrawService.instance
                if (s == null) {
                    toast("আগে Accessibility চালু করুন")
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } else {
                    s.showOverlay()
                    moveTaskToBack(true)
                }
            }
        })
        root.addView(text(
            "ব্যবহার: ড্রয়িং অ্যাপ খুলে ফ্রেমটা ক্যানভাসের ওপর টেনে বসান (কোণা ধরে ছোট-বড়) → ▶ চাপুন।\n" +
                "থামাতে: ■ বাটন বা ভলিউম ডাউন। ☰ ধরে বারটা সরাতে পারবেন। ▣ ফ্রেম লুকায়/দেখায়। ✕ বন্ধ।\n" +
                "টিপ: কন্ট্রোল বারটা ড্রয়িং এরিয়ার বাইরে রাখুন।", 13f
        ))
    }

    override fun onResume() {
        super.onResume()
        acc.text = if (DrawService.instance != null) "✔ Accessibility চালু আছে" else "✖ Accessibility বন্ধ — নিচের বাটনে চালু করুন"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun slider(parent: LinearLayout, title: String, min: Int, max: Int, init: Int, cb: ((Int) -> Unit)?): SeekBar {
        val tv = TextView(this)
        tv.text = "$title: $init"
        tv.setPadding(0, 16, 0, 0)
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = init - min
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                tv.text = "$title: ${p + min}"
                cb?.invoke(p + min)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        parent.addView(tv)
        parent.addView(sb)
        return sb
    }

    private fun process() {
        val s = src
        if (s == null) {
            toast("আগে ছবি বাছাই করুন")
            return
        }
        val mode = when (rg.checkedRadioButtonId) { r0.id -> 0; r1.id -> 1; else -> 2 }
        val grid = gridSb.progress + 80
        val edge = edgeSb.progress + 3
        val dark = darkSb.progress + 60
        status.text = "প্রসেস হচ্ছে…"
        Thread {
            val r = try { Tracer.trace(s, grid, mode, edge, dark) } catch (e: Throwable) { null }
            runOnUiThread {
                if (r == null || r.strokes.isEmpty()) {
                    status.text = "কোনো রেখা পাওয়া যায়নি — সংবেদনশীলতা/গাঢ়তা বাড়ান"
                } else {
                    Shared.strokes = r.strokes
                    Shared.gridW = r.w
                    Shared.gridH = r.h
                    Shared.fw = 0
                    val sc = max(1, 900 / max(r.w, r.h))
                    val pv = Tracer.preview(r, sc, false)
                    Shared.preview = pv
                    Shared.overlayPreview = Tracer.preview(r, 2, true)
                    img.setImageBitmap(pv)
                    status.text = "প্রস্তুত ✔ — মোট স্ট্রোক: ${r.strokes.size}"
                }
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) {
            data?.data?.let { load(it) }
        }
    }

    private fun load(uri: Uri) {
        try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, o) }
            var ss = 1
            while (max(o.outWidth, o.outHeight) / ss > 1600) ss *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = ss
            var bm = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, o2) }
            if (bm == null) {
                toast("ছবি খোলা যায়নি")
                return
            }
            try {
                val ori = contentResolver.openInputStream(uri).use {
                    ExifInterface(it!!).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
                }
                val deg = when (ori) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
                if (deg != 0f) {
                    val m = Matrix()
                    m.postRotate(deg)
                    bm = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
                }
            } catch (e: Exception) {}
            src = bm
            img.setImageBitmap(bm)
            status.text = "ছবি নেওয়া হয়েছে — এখন ‘প্রসেস’ চাপুন"
        } catch (e: Exception) {
            toast("ত্রুটি: ${e.message}")
        }
    }
}
