package cn.chlchun.yiyundomain.api;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface AddonPlayerData {
    int MAX_BYTES = 32768;

    record Entry(long revision, int schema, Optional<String> value) {
        public static final Entry EMPTY = new Entry(0, 0, Optional.empty());
    }

    CompletionStage<Entry> read(UUID player);

    CompletionStage<Boolean> compareAndSet(UUID player, long expectedRevision, int schema, Optional<String> value);

    default CompletionStage<Boolean> put(UUID player, long expectedRevision, int schema, String value) {
        return compareAndSet(player, expectedRevision, schema, Optional.of(value));
    }

    default CompletionStage<Boolean> delete(UUID player, long expectedRevision, int schema) {
        return compareAndSet(player, expectedRevision, schema, Optional.empty());
    }
}
