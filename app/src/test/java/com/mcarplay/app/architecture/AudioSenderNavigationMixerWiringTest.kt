package com.mcarplay.app.architecture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSenderNavigationMixerWiringTest {
    private val source = SourceTree.scan("audio/AudioSender.kt").code

    @Test
    fun musicBaseAttenuationDoesNotDependOnDedicatedNavigationCapture() {
        assertTrue(source.contains("val navigationMixer = navigationDucking?.let { NavigationAudioMixer(sampleRate, it) }"))
        assertTrue(source.contains("if (navigationMixer != null)"))
        assertTrue(source.contains("navigationMixer.mix(pcm, null, navigationDuckDb, musicAttenuationDb)"))
        assertFalse(source.contains("guidance"))
    }
}
