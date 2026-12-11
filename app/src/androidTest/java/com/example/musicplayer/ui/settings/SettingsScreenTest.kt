package com.example.musicplayer.ui.settings

// Context: Settings accessibility and lifecycle-aware state regression.

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun settingsRowsExposeSelectionAndCatchUpAfterLifecycleRestart() {
        val repository = AppSettingsRepository(InstrumentationRegistry.getInstrumentation().context)
        val previous = repository.themeMode.value
        lateinit var owner: LifecycleOwner
        lateinit var registry: LifecycleRegistry
        compose.runOnUiThread {
            owner = object : LifecycleOwner {
                override val lifecycle: Lifecycle get() = registry
            }
            registry = LifecycleRegistry(owner)
            registry.currentState = Lifecycle.State.RESUMED
            repository.setThemeMode(AppThemeMode.LIGHT)
        }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    MusicPlayerTheme(dynamicColor = false) {
                        SettingsScreen(repository, onBack = {})
                    }
                }
            }
            compose.onNodeWithText("Light").assertIsSelected()
            compose.onNodeWithText("Dark").assertIsNotSelected().performClick()
            compose.onNodeWithText("Dark").assertIsSelected()
            compose.runOnIdle { assertEquals(AppThemeMode.DARK, repository.themeMode.value) }

            compose.runOnIdle { registry.currentState = Lifecycle.State.CREATED }
            compose.runOnIdle { repository.setThemeMode(AppThemeMode.LIGHT) }
            compose.onNodeWithText("Dark").assertIsSelected()

            compose.runOnIdle { registry.currentState = Lifecycle.State.RESUMED }
            compose.waitUntil(5_000) {
                runCatching {
                    compose.onNodeWithText("Light").assertIsSelected()
                }.isSuccess
            }
            compose.onNodeWithText("Dark").assertIsNotSelected()
        } finally {
            compose.runOnUiThread {
                registry.currentState = Lifecycle.State.DESTROYED
                repository.setThemeMode(previous)
            }
        }
    }
}
