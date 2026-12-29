package de.majuwa.android.pdfscan.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.imaging.PageFormat
import de.majuwa.android.pdfscan.llm.Region
import de.majuwa.android.pdfscan.text.Box
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CropsDeviceTest {
    @Test
    fun anAreaBecomesSmallPicturesAndNotTheWholePage() {
        val photo = TestPhotos.file("crops.jpg")
        val bitmap = createBitmap(1240, 1754)
        bitmap.eraseColor(Color.rgb(230, 225, 210))
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        val region = Region(listOf(0), listOf(Box(0.1, 0.1, 0.6, 0.2)))

        val crops =
            runBlocking {
                PageRenderer().crops(
                    photo,
                    Page(photo.name),
                    PageFormat.A4,
                    listOf(region),
                )
            }.single()

        (crops.first + crops.second).forEach {
            val picture = BitmapFactory.decodeByteArray(it, 0, it.size)
            assertTrue(picture.width < 1000 && picture.height < 600)
            assertTrue(minOf(picture.width, picture.height) >= 100)
        }
        photo.delete()
    }
}
