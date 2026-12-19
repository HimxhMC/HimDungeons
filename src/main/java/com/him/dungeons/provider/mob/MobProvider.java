package com.him.dungeons.provider.mob;

import com.him.dungeons.provider.Provider;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

/**
 * 自定义生物适配器（MythicMobs 等）。
 */
public interface MobProvider extends Provider {

    /** 实体是否由本插件管理 */
    boolean isCustomMob(Entity entity);

    /** 物品是否由本插件管理 */
    boolean isCustomItem(ItemStack item);

    /** 生成自定义生物；失败返回 null */
    LivingEntity spawn(String mobName, Location location, int level);
}