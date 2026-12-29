package cn.chlchun.yiyundomain.paper.protection;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import org.bukkit.Bukkit;
import org.bukkit.block.BlockState;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.MountInventory;

final class ContainerAccess {
    private ContainerAccess() {}

    static boolean deniesEquipment(Guard guard, Player player, InventoryClickEvent event) {
        if (!(event.getInventory() instanceof MountInventory mount)) { return false; }
        int slot = event.getRawSlot();
        boolean equipment = slot >= 0 && slot < 2 || event.getAction() == InventoryAction.COLLECT_TO_CURSOR;
        if (!equipment && (event.getAction() != InventoryAction.MOVE_TO_OTHER_INVENTORY || slot < mount.getSize())) {
            return false;
        }
        if (!(mount.getHolder(false) instanceof Entity entity) || !Bukkit.isOwnedByCurrentRegion(entity) || ownedBy(player, entity)) { return false; }
        return (equipment || event.getCurrentItem() != null && EntityActions.equipment(entity, event.getCurrentItem().getType()))
                && guard.denies(player, entity.getLocation(), guard.id("entity.equip"));
    }

    static boolean deniesEquipment(Guard guard, Player player, InventoryDragEvent event) {
        return event.getInventory() instanceof MountInventory mount && (event.getRawSlots().contains(0) || event.getRawSlots().contains(1))
                && mount.getHolder(false) instanceof Entity entity && Bukkit.isOwnedByCurrentRegion(entity) && !ownedBy(player, entity)
                && guard.denies(player, entity.getLocation(), guard.id("entity.equip"));
    }

    private static boolean ownedBy(Player player, Entity entity) {
        return entity instanceof Tameable pet && player.getUniqueId().equals(pet.getOwnerUniqueId());
    }

    static boolean denies(Guard guard, Player player, Inventory inventory) {
        InventoryType type = inventory.getType();
        if (type == InventoryType.CRAFTING || type == InventoryType.CREATIVE || type == InventoryType.ENDER_CHEST
                || type == InventoryType.PLAYER) {
            return false;
        }
        if (inventory instanceof DoubleChestInventory chest) {
            return denies(guard, player, chest.getLeftSide()) || denies(guard, player, chest.getRightSide());
        }
        InventoryHolder holder = inventory.getHolder(false);
        if (holder instanceof BlockState state && state.isPlaced()) {
            int flag = guard.interactions().block(state.getType());
            return flag != Interactions.NONE && guard.denies(player, state.getLocation(), flag);
        }
        if (!(holder instanceof Entity entity) || entity instanceof Player) {
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            return !guard.platform().settings().advanced().protection().observeOnly();
        }
        if (ownedBy(player, entity)) {
            return false;
        }
        int flag = guard.interactions().entity(entity.getType());
        if (flag == Interactions.NONE) {
            if (entity instanceof ChestBoat) {
                flag = guard.id("container.chest");
            } else if (entity instanceof LivingEntity) {
                flag = guard.id("entity.storage");
            }
        }
        return flag != Interactions.NONE && guard.denies(player, entity.getLocation(), flag);
    }
}
