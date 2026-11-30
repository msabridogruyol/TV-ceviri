package com.msabri.tvceviri

import android.graphics.Bitmap
import android.graphics.Color

object Qr {
    fun bitmap(metin: String, boyut: Int): Bitmap? = try {
        val m = com.google.zxing.qrcode.QRCodeWriter()
            .encode(metin, com.google.zxing.BarcodeFormat.QR_CODE, boyut, boyut,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width)
            px[y * m.width + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
    } catch (e: Throwable) { null }
}
