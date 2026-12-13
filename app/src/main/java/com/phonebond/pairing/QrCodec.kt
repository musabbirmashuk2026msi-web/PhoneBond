package com.phonebond.pairing

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrCodec {
    fun encode(value: String, size: Int = 1024): Bitmap {
        require(value.length <= 8192) { "QR payload is too large" }
        require(size in 128..2048) { "QR size is out of range" }
        val hints = mapOf<com.google.zxing.EncodeHintType, Any>(
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            com.google.zxing.EncodeHintType.MARGIN to 2,
            com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, size, size, hints)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                pixels[y * size + x] =
                    if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    fun decodeYuv(
        yuvBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int
    ): String? {
        require(yuvBytes.isNotEmpty()) { "missing camera image" }
        require(width > 0 && height > 0) { "invalid camera dimensions" }
        require(rowStride >= width) { "invalid Y row stride" }
        require(pixelStride in 1..4) { "invalid Y pixel stride" }
        require(cropWidth > 0 && cropHeight > 0) { "invalid QR crop" }
        val source = PlanarYUVLuminanceSource(
            yuvBytes,
            rowStride,
            height,
            cropLeft,
            cropTop,
            cropWidth,
            cropHeight,
            false
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return runCatching {
            MultiFormatReader().decodeWithState(bitmap).text
        }.getOrNull()
    }
}
