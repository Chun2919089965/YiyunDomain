package cn.chlchun.yiyundomain.paper.craftengine;

import java.lang.reflect.Method;
import net.momirealms.craftengine.bukkit.entity.furniture.behavior.SeatFurnitureBehaviorTemplate;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureBehaviorTemplate;
import net.momirealms.craftengine.core.entity.furniture.hitbox.FurnitureHitBox;
import org.jspecify.annotations.Nullable;

record FurnitureSeats(@Nullable Class<?> template, @Nullable Method hitBoxSeats) {

    static FurnitureSeats detect() {
        try {
            return new FurnitureSeats(SeatFurnitureBehaviorTemplate.class, null);
        } catch (NoClassDefFoundError missingTemplate) {
            try {
                return new FurnitureSeats(null, FurnitureHitBox.class.getMethod("seats"));
            } catch (NoSuchMethodException missingSeats) {
                return new FurnitureSeats(null, null);
            }
        }
    }

    boolean isSeat(FurnitureBehaviorTemplate behavior) {
        return template != null && template.isInstance(behavior);
    }

    boolean hasSeats(@Nullable FurnitureHitBox hitBox) {
        if (hitBoxSeats == null || hitBox == null) {
            return false;
        }
        try {
            return hitBoxSeats.invoke(hitBox) instanceof Object[] seats && seats.length > 0;
        } catch (ReflectiveOperationException failure) {
            return true;
        }
    }
}
