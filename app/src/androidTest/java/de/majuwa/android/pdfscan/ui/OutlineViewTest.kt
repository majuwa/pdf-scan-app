package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Page
import de.majuwa.android.pdfscan.render.PageRenderer
import de.majuwa.android.pdfscan.render.TestPhotos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

private const val WIDTH = 600
private const val HEIGHT = 800
private const val TIMEOUT_MS = 10_000L

/** The first rendering in a fresh process runs interpreted: over a minute on an emulator without KVM. */
private const val FIRST_RENDER_MS = 240_000L

@RunWith(AndroidJUnit4::class)
class OutlineViewTest {
    @get:Rule
    val compose = createComposeRule()

    private val description =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.outline_description)

    @Test
    fun aCornerFollowsTheFingerAlsoInTheSecondDrag() {
        val photo = TestPhotos.writeJpeg(TestPhotos.quarters(WIDTH, HEIGHT), "outline.jpg")
        val images = PageImages(PageRenderer(), TestPhotos::file)
        var page by mutableStateOf(Page(photo.name))
        compose.setContent {
            // Stored outlines come back to the view as they do in the app.
            MaterialTheme(lightColorScheme()) {
                OutlineView(images, page, Modifier.fillMaxSize()) { page = page.copy(outline = it) }
            }
        }
        compose.waitUntil(FIRST_RENDER_MS) {
            compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
        }

        // Looks at the drawn handle while the finger is still down.
        fun dragTopLeft(drag: Int) {
            val node = compose.onNodeWithContentDescription(description)
            var target = Offset.Zero
            node.performTouchInput {
                val frame = PhotoFrame(WIDTH, HEIGHT, width, height, 28.dp.toPx(), 0)
                val corner = frame.toScreen(page.outline.topLeft)
                val delta = Offset(frame.width * 0.1f, frame.height * 0.1f)
                target = Offset(corner.x, corner.y) + delta
                down(Offset(corner.x, corner.y))
                moveBy(delta)
            }
            compose.waitForIdle()
            val shown = node.captureToImage().toPixelMap()[target.x.roundToInt(), target.y.roundToInt()]
            node.performTouchInput { up() }
            compose.waitForIdle()
            assertEquals("handle in drag $drag", lightColorScheme().primary.toArgb(), shown.toArgb())
        }

        dragTopLeft(1)
        val first = page.outline.topLeft
        dragTopLeft(2)
        val second = page.outline.topLeft

        assertTrue("first drag: $first", first.x > 0.1 && first.y > 0.1)
        assertTrue("second drag: $first to $second", second.x > first.x + 0.05 && second.y > first.y + 0.05)
    }
}
