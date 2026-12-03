package com.nur.inkdraw

import android.graphics.Bitmap

object Shared {
    // গ্রিড কোঅর্ডিনেটে স্ট্রোক: x0,y0,x1,y1,...
    var strokes: List<FloatArray> = emptyList()
    var gridW = 0
    var gridH = 0
    var speed = 60            // 1..100
    var preview: Bitmap? = null
    var overlayPreview: Bitmap? = null
    // ফ্রেমের অবস্থান (স্ক্রিন পিক্সেল)
    var fx = 0
    var fy = 0
    var fw = 0
    var fh = 0
    var offX = 0
    var offY = 0
}
