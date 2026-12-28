package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import java.util.List;
import java.util.Optional;

public interface DomainFlags {
    record Definition(FlagSpec spec, boolean enabled, boolean defaultValue, boolean grantOwner, Optional<Boolean> forced, List<FlagKey> leaves) {
        public Definition { leaves = List.copyOf(leaves); }
    }

    List<FlagKey> keys();
    Optional<Definition> definition(FlagKey key);
}
