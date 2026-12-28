package de.majuwa.android.pdfscan.ui

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.MainActivity
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Another app and the launcher can each start an activity. Neither changes the stored scan here. */
@RunWith(AndroidJUnit4::class)
class SecondActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun aSecondActivitySharesTheScanAndKeepsTheFileOfAnExport() {
        val first = start()
        // Named like the file of a running export.
        val export = File.createTempFile("export-", ".pdf", instrumentation.targetContext.cacheDir)
        try {
            val second = start()
            try {
                assertNotSame(first, second)
                assertSame(model(first).scan, model(second).scan)
                assertTrue(export.exists())
            } finally {
                instrumentation.runOnMainSync { second.finish() }
            }
        } finally {
            instrumentation.runOnMainSync { first.finish() }
            export.delete()
        }
    }

    private fun start(): MainActivity {
        val intent =
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        return instrumentation.startActivitySync(intent) as MainActivity
    }

    private fun model(activity: MainActivity): ScanViewModel {
        lateinit var model: ScanViewModel
        instrumentation.runOnMainSync { model = ViewModelProvider(activity)[ScanViewModel::class.java] }
        return model
    }
}
