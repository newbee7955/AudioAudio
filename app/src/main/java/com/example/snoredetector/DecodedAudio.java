package com.example.snoredetector;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/** Pulls only enough codec buffers to serve the next window. All resources belong to the worker. */
final class DecodedAudio implements Closeable {
    static final class NoTrack extends IOException {
        NoTrack() { super("未找到音轨"); }
    }
    interface StopCheck { void check(); }

    private final MediaExtractor extractor = new MediaExtractor();
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final StopCheck stop;
    private final ArrayDeque<PcmWindows.Window> previousFormat = new ArrayDeque<>();
    private MediaCodec codec;
    private PcmWindows windows;
    private boolean inputDone, outputDone, raw;
    private ByteBuffer rawBuffer;
    private int rate, channels, encoding;
    private long firstWantedUs = Long.MIN_VALUE;
    long durationUs;

    DecodedAudio(Context context, Uri uri, StopCheck stop) throws IOException {
        this(context, uri, stop, 0, false);
    }

    DecodedAudio(Context context, Uri uri, StopCheck stop, long resumeUs, boolean alignModelWindow) throws IOException {
        this.stop = stop;
        try {
            try {
                extractor.setDataSource(context, uri, null);
            } catch (SecurityException denied) {
                throw new IOException("文件读取权限已失效，请重新选择文件",denied);
            } catch (java.io.FileNotFoundException missing) {
                throw new IOException("无法打开原文件，请确认文件仍在原位置",missing);
            } catch (IOException | RuntimeException damaged) {
                throw new IOException("无法读取媒体，文件可能已损坏或格式不受支持",damaged);
            }
            int index = 0;
            for (; index < extractor.getTrackCount(); index++) {
                String mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) break;
            }
            if (index == extractor.getTrackCount()) throw new NoTrack();
            MediaFormat track = extractor.getTrackFormat(index);
            extractor.selectTrack(index);
            if (resumeUs > 0) {
                long origin = extractor.getSampleTime();
                long windowUs = YAMNetClassifier.INPUT_SIZE * 1000000L / PcmWindows.RATE;
                firstWantedUs = alignModelWindow && origin >= 0 && resumeUs > origin
                        ? origin + (resumeUs - origin) / windowUs * windowUs : resumeUs;
                // Decode a short lead-in for codec priming, then trim to the exact saved PCM boundary.
                extractor.seekTo(Math.max(0, firstWantedUs - 250000), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }
            durationUs = track.containsKey(MediaFormat.KEY_DURATION) ? track.getLong(MediaFormat.KEY_DURATION) : 0;
            String mime = track.getString(MediaFormat.KEY_MIME);
            raw = "audio/raw".equals(mime);
            if (raw) {
                setFormat(track);
                int size = track.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                        ? track.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 64 * 1024;
                rawBuffer = ByteBuffer.allocateDirect(Math.max(size, 64 * 1024));
            } else {
                MediaCodecList decoders = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
                String primary = decoders.findDecoderForFormat(track);
                String alternate = alternateDecoder(decoders,track,mime,primary);
                codec = CodecStartup.open(primary,alternate,name -> startDecoder(name,mime,track),stop::check);
            }
        } catch (IOException | RuntimeException error) {
            close();
            throw error;
        }
    }

    private static String alternateDecoder(MediaCodecList list, MediaFormat track, String mime, String primary) {
        for (MediaCodecInfo candidate : list.getCodecInfos()) {
            if (candidate.isEncoder() || candidate.getName().equals(primary)) continue;
            if (android.os.Build.VERSION.SDK_INT >= 29 && candidate.isAlias()) continue;
            for (String type : candidate.getSupportedTypes()) {
                if (!mime.equalsIgnoreCase(type)) continue;
                try {
                    if (candidate.getCapabilitiesForType(type).isFormatSupported(track)) return candidate.getName();
                } catch (IllegalArgumentException ignored) {}
            }
        }
        return null;
    }

    private static MediaCodec startDecoder(String name, String mime, MediaFormat track) throws IOException {
        MediaCodec candidate = null;
        String decoderName = name == null ? mime : name;
        try {
            candidate = name == null ? MediaCodec.createDecoderByType(mime) : MediaCodec.createByCodecName(name);
            decoderName = candidate.getName();
            candidate.configure(track,null,null,0);
            candidate.start();
            return candidate;
        } catch (IOException | RuntimeException error) {
            if (candidate != null) {
                try { candidate.release(); } catch (RuntimeException release) { error.addSuppressed(release); }
            }
            String fallback = "设备解码服务未能响应";
            if (error instanceof MediaCodec.CodecException) {
                String diagnostic = ((MediaCodec.CodecException) error).getDiagnosticInfo();
                if (diagnostic != null && !diagnostic.isEmpty()) fallback = diagnostic;
            }
            String message = "音轨解码器 " + decoderName + " 启动失败（" + CodecStartup.reason(error,fallback) + "）";
            android.util.Log.w("DecodedAudio",message,error);
            throw new IOException(message,error);
        }
    }

    PcmWindows.Window next() {
        for (;;) {
            stop.check();
            PcmWindows.Window w = previousFormat.poll();
            if (w == null && windows != null) w = windows.poll();
            if (w != null || outputDone) return w;
            if (raw) {
                rawBuffer.clear();
                int size = extractor.readSampleData(rawBuffer, 0);
                if (size < 0) {
                    finish();
                } else {
                    rawBuffer.position(0).limit(size);
                    windows.acceptFrom(rawBuffer, extractor.getSampleTime(), firstWantedUs);
                    extractor.advance();
                }
            } else {
                pumpCodec();
            }
        }
    }

    private void pumpCodec() {
        if (!inputDone) {
            int index = codec.dequeueInputBuffer(10000);
            if (index >= 0) {
                ByteBuffer source = codec.getInputBuffer(index);
                source.clear();
                int length = extractor.readSampleData(source, 0);
                if (length < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    inputDone = true;
                } else {
                    codec.queueInputBuffer(index, 0, length, extractor.getSampleTime(), 0);
                    extractor.advance();
                }
            }
        }
        int out = codec.dequeueOutputBuffer(info, 10000);
        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            setFormat(codec.getOutputFormat());
        } else if (out >= 0) {
            try {
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    if (windows == null) setFormat(codec.getOutputFormat(out));
                    ByteBuffer data = codec.getOutputBuffer(out).duplicate();
                    data.limit(info.offset + info.size).position(info.offset);
                    windows.acceptFrom(data, info.presentationTimeUs, firstWantedUs);
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) finish();
            } finally {
                codec.releaseOutputBuffer(out, false);
            }
        }
    }

    private void setFormat(MediaFormat format) {
        int newRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int newChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        int newEncoding = format.containsKey("pcm-encoding") ? format.getInteger("pcm-encoding") : 2;
        if (newRate == rate && newChannels == channels && newEncoding == encoding) return;
        if (windows != null) {
            windows.finish();
            PcmWindows.Window tail;
            while ((tail = windows.poll()) != null) previousFormat.add(tail);
        }
        rate = newRate;
        channels = newChannels;
        encoding = newEncoding;
        windows = new PcmWindows(rate, channels, encoding, YAMNetClassifier.INPUT_SIZE);
    }

    private void finish() {
        outputDone = true;
        if (windows != null) windows.finish();
    }

    @Override public void close() {
        if (codec != null) {
            try { codec.stop(); } catch (RuntimeException ignored) {}
            codec.release();
            codec = null;
        }
        extractor.release();
    }
}
