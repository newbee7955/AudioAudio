package com.example.snoredetector;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class WaveClip extends OutputStream {
    private static final int HEADER = 44;
    private final RandomAccessFile stream;

    WaveClip(File destination, int rate) throws IOException {
        File part = partial(destination);
        if (rate <= 0 || destination.exists() || !part.createNewFile()) {
            throw new IOException("录音文件已存在或采样率无效");
        }
        stream = new RandomAccessFile(part, "rw");
        try {
            stream.write(header(rate, 0));
        } catch (IOException error) {
            stream.close();
            throw error;
        }
    }

    static File partial(File file) { return new File(file.getPath() + ".part"); }
    @Override public void write(int value) throws IOException { stream.write(value); }
    @Override public void write(byte[] data, int offset, int size) throws IOException { stream.write(data, offset, size); }
    @Override public void close() throws IOException { stream.close(); }

    private static byte[] header(int rate, int size) {
        ByteBuffer h = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(0x46464952).putInt(36 + size).putInt(0x45564157);
        h.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1);
        h.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        h.putInt(0x61746164).putInt(size);
        return h.array();
    }

    private static ByteBuffer readHeader(RandomAccessFile file) throws IOException {
        byte[] bytes = new byte[HEADER];
        file.readFully(bytes);
        ByteBuffer h = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (h.getInt(0) != 0x46464952 || h.getInt(8) != 0x45564157 || h.getInt(12) != 0x20746d66 ||
                h.getInt(16) != 16 || h.getShort(20) != 1 || h.getShort(22) != 1 ||
                h.getInt(24) <= 0 || h.getShort(32) != 2 || h.getShort(34) != 16 || h.getInt(36) != 0x61746164) {
            throw new IOException("录音文件头无效");
        }
        return h;
    }

    static int sampleRate(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            return readHeader(in).getInt(24);
        }
    }

    static boolean isPlayable(File file) {
        if (!file.isFile() || file.length() <= HEADER) return false;
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            ByteBuffer h = readHeader(in);
            long bytes = in.length() - HEADER;
            return (bytes & 1) == 0 && h.getInt(40) == bytes && h.getInt(4) == bytes + 36;
        } catch (IOException e) {
            return false;
        }
    }

    static boolean recover(File destination, int expectedRate) throws IOException {
        if (isPlayable(destination)) {
            if (sampleRate(destination) != expectedRate) throw new IOException("录音采样率不一致");
            return true;
        }
        File part = partial(destination);
        if (!part.isFile() || part.length() < HEADER + 2L) return false;
        try (RandomAccessFile in = new RandomAccessFile(part, "rw")) {
            int rate = readHeader(in).getInt(24);
            if (rate != expectedRate) throw new IOException("录音采样率不一致");
            long bytes = (in.length() - HEADER) & ~1L;
            if (bytes > Integer.MAX_VALUE - HEADER) throw new IOException("录音文件过大");
            in.setLength(HEADER + bytes);
            in.seek(0);
            in.write(header(rate, (int) bytes));
            in.getFD().sync();
        }
        if (!isPlayable(part) || !part.renameTo(destination)) throw new IOException("无法完成录音文件保存");
        return true;
    }
}
