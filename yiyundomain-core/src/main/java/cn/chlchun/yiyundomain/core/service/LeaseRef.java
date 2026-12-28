package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record LeaseRef(UUID contractId, long version) {
    public static @Nullable LeaseRef of(@Nullable DomainRecord record) {
        if (record == null || record.rental() == null || record.rental().lease() == null) {
            return null;
        }
        return new LeaseRef(record.rental().lease().contractId(), record.domain().version());
    }
}
