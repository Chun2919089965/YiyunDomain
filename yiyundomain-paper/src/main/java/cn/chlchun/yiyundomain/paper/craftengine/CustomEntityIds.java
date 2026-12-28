package cn.chlchun.yiyundomain.paper.craftengine;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import net.momirealms.craftengine.bukkit.api.CraftEngineEntities;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.entity.Entity;
import org.jspecify.annotations.Nullable;

final class CustomEntityIds {

    private final AtomicReference<@Nullable Function<Entity, @Nullable Key>> lookup;
    private final Consumer<LinkageError> warn;

    static CustomEntityIds connect(Consumer<LinkageError> warn) {
        Function<Entity, @Nullable Key> lookup = null;
        try {
            lookup = CraftEngineEntities::getCustomEntityId;
        } catch (LinkageError failure) {
            warn.accept(failure);
        }
        return new CustomEntityIds(lookup, warn);
    }

    CustomEntityIds(@Nullable Function<Entity, @Nullable Key> lookup, Consumer<LinkageError> warn) {
        this.lookup = new AtomicReference<>(lookup);
        this.warn = warn;
    }

    @Nullable String id(Entity entity) {
        Function<Entity, @Nullable Key> current = lookup.get();
        if (current == null) {
            return null;
        }
        try {
            Key id = current.apply(entity);
            return id == null ? null : id.asString();
        } catch (LinkageError failure) {
            if (lookup.compareAndSet(current, null)) {
                warn.accept(failure);
            }
            return null;
        }
    }
}
