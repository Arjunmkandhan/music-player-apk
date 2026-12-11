package com.example.musicplayer

// Context: Installs an offline AAC fixture for remote playlist registration and playback tests.

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun File.writeRemoteAudioFixture() {
    InstrumentationRegistry.getInstrumentation().context.assets.open("remote-track-fixture.m4a").use { input ->
        outputStream().use { output -> input.copyTo(output) }
    }
}
