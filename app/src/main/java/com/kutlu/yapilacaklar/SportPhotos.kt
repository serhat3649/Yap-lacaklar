package com.kutlu.yapilacaklar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.File
import java.time.LocalDate

/** İlerleme fotoğrafları; yalnızca uygulamanın özel klasöründe durur, buluta yedeklenmez. */
object SportPhotos {
    private const val MAX_SIDE = 1600

    private fun dir(ctx: Context) = File(ctx.filesDir, "progress").apply { mkdirs() }

    /** Eskiden yeniye; dosya adı çekildiği gündür. */
    fun list(ctx: Context): List<File> = dir(ctx).listFiles()?.sortedBy { it.name } ?: emptyList()

    fun date(photo: File): LocalDate = LocalDate.parse(photo.nameWithoutExtension)

    /** Kameradan gelen dosyayı küçültüp bugünün fotoğrafı olarak saklar, geçici dosyayı siler. */
    fun save(ctx: Context, shot: File) {
        val bitmap = decode(shot, MAX_SIDE)
        File(dir(ctx), "${LocalDate.now()}.jpg").outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        shot.delete()
    }

    /** Fotoğrafı dik yönde ve en uzun kenarı [maxSide] olacak şekilde açar. */
    fun decode(file: File, maxSide: Int): Bitmap {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return BitmapFactory.decodeFile(file.path)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        }
    }
}
