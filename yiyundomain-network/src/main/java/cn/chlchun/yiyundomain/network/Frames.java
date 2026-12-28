/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;

/// 代理中转连接上的帧：4 字节长度、1 字节类型，后面是 UTF-8 文本。
final class Frames {

    static final byte PING = 0;
    static final byte DATA = 1;
    /// 代理已经收下一条数据。按发送顺序回复，不带内容。
    static final byte ACK = 2;
    static final byte HELLO = 3;

    /// 认证之前只接受很小的帧。
    static final int MAX_HELLO = 1024;
    static final int MAX_DATA = 4 * 1024 * 1024;

    record Frame(byte type, String text) {
    }

    private Frames() {
    }

    static void write(DataOutputStream out, byte type, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        synchronized (out) {
            out.writeInt(bytes.length);
            out.writeByte(type);
            out.write(bytes);
            out.flush();
        }
    }

    static Frame read(DataInputStream in, int max) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > max) {
            throw new IOException("数据长度不正确: " + length);
        }
        byte type = in.readByte();
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new Frame(type, new String(bytes, StandardCharsets.UTF_8));
    }

    /// 握手：双方各出一个随机数，用共享密钥签名，证明自己知道密钥而不发送密钥。
    ///
    /// @param server   连接方的标识
    /// @param nonce    这一方的随机数
    /// @param proof    对双方随机数的签名；代理的第一帧没有
    record Hello(int protocol, @Nullable ServerId server, String nonce, @Nullable String proof, @Nullable String error) {

        String encode() {
            return RecordCodec.encode(this, Hello.class).toString();
        }

        static Hello decode(Frame frame) throws IOException {
            if (frame.type != HELLO) {
                throw new IOException("握手内容不正确");
            }
            try {
                return RecordCodec.decode(JsonParser.parseString(frame.text), Hello.class);
            } catch (JsonParseException | IllegalArgumentException e) {
                throw new IOException("握手内容不正确", e);
            }
        }
    }

    static String nonce() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static String challenge(String role, ServerId server, String proxyNonce, String serverNonce) {
        return String.join("\n", EnvelopeCodec.FORMAT, Integer.toString(EnvelopeCodec.PROTOCOL), "relay", role,
                server.value(), proxyNonce, serverNonce);
    }
}
