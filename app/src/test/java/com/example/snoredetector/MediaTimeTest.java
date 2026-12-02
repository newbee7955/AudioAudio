package com.example.snoredetector;

import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.SoundEvent;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaTimeTest {
    @Test public void shortImportsAndTheirEventsRetainMilliseconds() {
        assertEquals("00:00.100",new ImportedAudioAnalysis("voice.wav","voice.wav",100).getFormattedDuration());
        assertEquals("00:00 - 00:00.100",new SoundEvent(0,100,"Speech",0.8f).getTimeRange());
    }
    @Test public void ordinaryDurationsKeepTheirMinutesAndSeconds() {
        assertEquals("01:05",new ImportedAudioAnalysis("voice.wav","voice.wav",65000).getFormattedDuration());
        assertEquals("01:05 - 01:06",new SoundEvent(65000,66000,"Speech",0.8f).getTimeRange());
    }
}
