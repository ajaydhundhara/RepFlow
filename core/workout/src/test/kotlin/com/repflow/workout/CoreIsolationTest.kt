package com.repflow.workout

import org.junit.Assert.assertFalse
import org.junit.Test

class CoreIsolationTest {
    @Test fun `core runtime classpath contains no Android UI or persistence types`() {
        listOf(
            "android.os.SystemClock", "androidx.compose.runtime.Composer",
            "androidx.room.RoomDatabase", "androidx.lifecycle.ViewModel",
            "android.speech.tts.TextToSpeech",
        ).forEach { name ->
            assertFalse(name, runCatching { Class.forName(name) }.isSuccess)
        }
    }
}
