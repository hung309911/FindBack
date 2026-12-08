package com.findback.app.core.utils
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.util.UUID
object MediaStore {
    fun cameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        return FileProvider.getUriForFile(context, context.packageName+".files", File(dir, "${UUID.randomUUID()}.jpg"))
    }
    /** Decode bounded pixels and re-encode: GPS and other EXIF metadata never leave the device. */
    fun importImage(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth>0 && bounds.outHeight>0) { "The photo could not be decoded." }
        var sample = 1
        while (bounds.outWidth/sample>2048 || bounds.outHeight/sample>2048)sample *= 2
        val original = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("The photo could not be decoded.")
        val orientation = resolver.openInputStream(uri).use { stream -> if (stream == null)(0 to false) else runCatching { val exif = ExifInterface(stream)
                exif.rotationDegrees to exif.isFlipped }.getOrDefault(0 to false) }
        val rotation = orientation.first
        val matrix = Matrix().apply { if (orientation.second)postScale(-1f, 1f)
            postRotate(rotation.toFloat()) }
        val oriented = if (rotation == 0 && !orientation.second)original else Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
        val file = File(File(context.filesDir, "media").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { oriented.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (oriented !== original)oriented.recycle()
        original.recycle()
        return Uri.fromFile(file).toString()
    }
    fun qr(token: String, size: Int = 720): Bitmap {
        val matrix = QRCodeWriter().encode("findback://tag/$token", BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 4))
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { for (y in 0 until size)for (x in 0 until size)setPixel(x, y, if (matrix[x, y])Color.rgb(7, 18, 47) else Color.WHITE) }
    }
    fun shareQr(context: Context, token: String) {
        val file = File(File(context.filesDir, "media").apply { mkdirs() }, "findback-tag.png")
        file.outputStream().use { qr(token).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName+".files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "image/png";putExtra(Intent.EXTRA_STREAM, uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share FindBack QR"))
    }
}
