package de.majuwa.android.pdfscan.ui

import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.majuwa.android.pdfscan.MainActivity
import de.majuwa.android.pdfscan.draft.ScanState
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val TIMEOUT_MILLIS = 10_000L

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
                assertSame(openScan(first).session, openScan(second).session)
                assertTrue(export.exists())
            } finally {
                instrumentation.runOnMainSync { second.finish() }
            }
        } finally {
            instrumentation.runOnMainSync { first.finish() }
            export.delete()
        }
    }

    @Test
    fun aDeleteInOneActivityShowsTheListInTheOther() {
        val first = start()
        try {
            val before = openScan(first).id
            instrumentation.runOnMainSync { model(first).library.rename(before, "kept") }
            // A new scan asked for before the name is stored would use this still empty one again.
            runBlocking {
                withTimeout(TIMEOUT_MILLIS) {
                    model(first).library.scan.first {
                        (it as? ScanState.Ready)?.draft?.name ==
                            "kept"
                    }
                }
            }
            instrumentation.runOnMainSync { model(first).library.newScan() }
            val made = awaitCurrent(first) { it.id != before }
            val second = start()
            try {
                assertSame(made.session, openScan(second).session)

                instrumentation.runOnMainSync { model(first).library.delete(made.id) }

                runBlocking {
                    withTimeout(TIMEOUT_MILLIS) { model(second).screen.first { it == Screen.Library } }
                }
            } finally {
                instrumentation.runOnMainSync { second.finish() }
            }
        } finally {
            instrumentation.runOnMainSync { first.finish() }
        }
    }

    private fun openScan(activity: MainActivity) = awaitCurrent(activity) { true }

    private fun awaitCurrent(
        activity: MainActivity,
        wanted: (OpenedScan) -> Boolean,
    ): OpenedScan {
        val library = model(activity).library
        return runBlocking {
            withTimeout(TIMEOUT_MILLIS) { library.current.filterNotNull().first(wanted) }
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
        val get = { model = ViewModelProvider(activity)[ScanViewModel::class.java] }
        // Also asked from within a block on the main thread.
        if (Looper.myLooper() == Looper.getMainLooper()) get() else instrumentation.runOnMainSync { get() }
        return model
    }
}
