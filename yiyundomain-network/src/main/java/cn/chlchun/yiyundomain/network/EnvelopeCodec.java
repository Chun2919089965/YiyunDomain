/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;

/// 信封和文本的互转。文本是 `签名 + JSON`，签名是用共享密钥算出的 HMAC-SHA256，没有密钥的人不能伪造或修改消息。
public final class EnvelopeCodec {

    /// 消息格式的版本。改动不兼容时加一，版本不同的服务器互不通信。
    public static final int PROTOCOL = 1;
    static final String FORMAT = "yiyundomain:beta9/network";

    /// 密钥的最小长度。
    public static final int MIN_SECRET = 16;

    private static final String ALGORITHM = "HmacSHA256";
    private static final int SIGNATURE_LENGTH = 64;

    private final SecretKeySpec key;

    /// 无法接受的消息。
    public static final class RejectedException extends Exception {

        private static final long serialVersionUID = 1L;

        RejectedException(String message) {
            super(message);
        }
    }

    public EnvelopeCodec(String secret) {
        if (secret.length() < MIN_SECRET) {
            throw new IllegalArgumentException("共享密钥至少 " + MIN_SECRET + " 个字符");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /// 对一段内容签名，返回十六进制。
    String sign(String content) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /// 比较用时与内容无关，不会泄露签名的前几位是否正确。
    boolean verify(String content, String signature) {
        return MessageDigest.isEqual(sign(content).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    public String encode(Envelope envelope) {
        JsonObject json = new JsonObject();
        json.addProperty("format", FORMAT);
        json.addProperty("v", PROTOCOL);
        json.addProperty("id", envelope.id().toString());
        json.addProperty("from", envelope.from().value());
        if (envelope.to() != null) {
            json.addProperty("to", envelope.to().value());
        }
        json.addProperty("at", envelope.at().toEpochMilli());
        json.add("body", RecordCodec.encode(envelope.body(), Message.class));
        String text = json.toString();
        return sign(text) + text;
    }

    private record Signed(UUID id, ServerId from, @Nullable ServerId to, Instant at, JsonObject body) { }

    private Signed read(String text) throws RejectedException {
        if (text.length() <= SIGNATURE_LENGTH || !verify(text.substring(SIGNATURE_LENGTH), text.substring(0, SIGNATURE_LENGTH))) {
            throw new RejectedException("签名不正确，请检查各服务器的 secret 是否相同");
        }
        try {
            JsonObject json = JsonParser.parseString(text.substring(SIGNATURE_LENGTH)).getAsJsonObject();
            if (!(json.get("format") instanceof JsonPrimitive format) || !FORMAT.equals(format.getAsString())) {
                throw new RejectedException("跨服消息格式不兼容，请统一更新代理和所有后端");
            }
            if (!(json.get("v") instanceof JsonPrimitive version) || !version.isNumber()
                    || !Integer.toString(PROTOCOL).equals(version.getAsString())) {
                throw new RejectedException("跨服协议版本不匹配，本服是 " + PROTOCOL + "，请把插件更新到同一个版本");
            }
            return new Signed(UUID.fromString(json.get("id").getAsString()), new ServerId(json.get("from").getAsString()),
                    json.has("to") ? new ServerId(json.get("to").getAsString()) : null,
                    Instant.ofEpochMilli(json.get("at").getAsLong()), json.get("body").getAsJsonObject());
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException | NullPointerException
                 | UnsupportedOperationException | ClassCastException e) {
            throw new RejectedException("内容无法解析: " + e.getMessage());
        }
    }

    private Signed stored(OutboxMessage message) throws RejectedException {
        Signed signed = read(message.payload());
        if (!signed.id.equals(message.id()) || !signed.from.equals(message.origin()) || !signed.at.equals(message.createdAt())) {
            throw new RejectedException("发件箱记录与消息不匹配");
        }
        return signed;
    }

    void validateForPublish(OutboxMessage message) throws RejectedException {
        stored(message);
    }

    @Nullable Envelope decodeStored(OutboxMessage message, ServerId self) throws RejectedException {
        return decode(stored(message), self);
    }

    /// @param self 自己的标识；自己发出的和发给别人的消息返回空
    public @Nullable Envelope decode(String text, ServerId self) throws RejectedException {
        return decode(read(text), self);
    }

    private static @Nullable Envelope decode(Signed signed, ServerId self) throws RejectedException {
        if (signed.from.equals(self) || (signed.to != null && !signed.to.equals(self))) { return null; }
        try {
            return new Envelope(signed.id, signed.from, signed.to, signed.at, RecordCodec.decode(signed.body, Message.class));
        } catch (IllegalArgumentException e) {
            throw new RejectedException("内容无法解析: " + e.getMessage());
        }
    }
}
