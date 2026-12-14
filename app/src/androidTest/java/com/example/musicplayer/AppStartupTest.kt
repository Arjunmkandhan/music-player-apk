package com.example.musicplayer

// Context: Exercises launcher startup and the Browse sharing provider on Android.

import android.Manifest
import android.os.Build
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.ui.browse.BrowseFileProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppStartupTest {
    @Test
    fun launcherResumesAndSurvivesRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.recreate()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun launcherResumesWithStandardStorageAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissions.forEach { instrumentation.uiAutomation.grantRuntimePermission(packageName, it) }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.recreate()
            instrumentation.waitForIdleSync()
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun browseProviderExposesSharesheetFilesThroughTemporaryGrants() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val authority = "${context.packageName}.browse-files"
        val provider = checkNotNull(context.packageManager.resolveContentProvider(authority, 0))
        assertEquals(BrowseFileProvider::class.java.name, provider.name)
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)

        val directory = File(context.cacheDir, "browse-share").apply { mkdirs() }
        val file = File.createTempFile("share-smoke", ".txt", directory)
        try {
            file.writeText("Browse sharing")
            val uri = FileProvider.getUriForFile(context, authority, file)
            val contents = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            assertEquals("Browse sharing", contents)
        } finally {
            file.delete()
        }
    }
}
