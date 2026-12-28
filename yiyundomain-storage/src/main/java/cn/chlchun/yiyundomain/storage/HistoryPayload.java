package cn.chlchun.yiyundomain.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.zip.Deflater;
import java.util.zip.InflaterInputStream;
import org.jspecify.annotations.Nullable;

record HistoryPayload(int codec, byte[] bytes) {
    static final int VERSION = 1;
    private static final int MAX_BYTES = 16 * 1024 * 1024 - 1;

    static final class Encoder implements AutoCloseable {
        private @Nullable Deflater compressor;
        private byte[] buffer = new byte[0];

        HistoryPayload encode(String json) {
            byte[] raw = json.getBytes(StandardCharsets.UTF_8);
            if (raw.length > MAX_BYTES) {
                throw new IllegalArgumentException("历史记录必须小于 16 MiB");
            }
            if (raw.length >= 512) {
                if (compressor == null) {
                    compressor = new Deflater(Deflater.BEST_SPEED);
                    buffer = new byte[8192];
                } else {
                    compressor.reset();
                }
                compressor.setInput(raw);
                compressor.finish();
                ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(8192, raw.length / 2));
                while (!compressor.finished()) {
                    int count = compressor.deflate(buffer);
                    if (output.size() + count >= raw.length) {
                        return new HistoryPayload(0, raw);
                    }
                    output.write(buffer, 0, count);
                }
                return new HistoryPayload(1, output.toByteArray());
            }
            return new HistoryPayload(0, raw);
        }

        @Override
        public void close() {
            if (compressor != null) {
                compressor.close();
            }
        }
    }

    static String read(ResultSet row) throws SQLException {
        if (row.getInt("payload_version") != VERSION) {
            throw new SQLException("未知的历史格式");
        }
        return new HistoryPayload(row.getInt("codec"), row.getBytes("payload")).decode();
    }

    String decode() throws SQLException {
        byte[] raw = bytes;
        if (codec == 1) {
            try (var stream = new InflaterInputStream(new ByteArrayInputStream(bytes))) {
                raw = stream.readNBytes(MAX_BYTES + 1);
            } catch (IOException failure) {
                throw new SQLException("历史记录损坏", failure);
            }
        } else if (codec != 0) {
            throw new SQLException("未知的历史编码: " + codec);
        }
        if (raw.length > MAX_BYTES) {
            throw new SQLException("历史记录过大");
        }
        return new String(raw, StandardCharsets.UTF_8);
    }
}
