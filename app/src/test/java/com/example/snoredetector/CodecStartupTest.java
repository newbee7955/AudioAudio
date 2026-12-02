package com.example.snoredetector;

import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class CodecStartupTest {
    @Test public void startTimeoutReleasesThenReopensTheOnlyDecoder() throws Exception {
        List<String> tries = new ArrayList<>();
        String opened = CodecStartup.open("aac",null,name -> {
            tries.add(name);
            if (tries.size()==1) throw new IOException("start timed out");
            return "ready";
        },() -> {});
        assertEquals("ready",opened);
        assertEquals(Arrays.asList("aac","aac"),tries);
    }

    @Test public void triesOneSupportedAlternativeAndKeepsItsFailure() {
        List<String> tries = new ArrayList<>();
        try {
            CodecStartup.open("hardware","software",name -> { tries.add(name); throw new IOException(name); },() -> {});
            fail("both starts failed");
        } catch (IOException finalError) {
            assertEquals("software",finalError.getMessage());
            assertEquals("hardware",finalError.getSuppressed()[0].getMessage());
        }
        assertEquals(Arrays.asList("hardware","software"),tries);
    }

    @Test public void diagnosticMessagesNeverShowAnEmptyReason() {
        assertEquals("声音解码器启动失败",CodecStartup.reason(new IOException(" "), "声音解码器启动失败"));
        assertEquals("文件已移除",CodecStartup.reason(new IOException("文件已移除"), "无法读取媒体"));
    }
}
