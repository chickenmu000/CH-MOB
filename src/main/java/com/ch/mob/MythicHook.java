package com.ch.mob;

import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;

import java.util.Optional;

/** MythicMobs 몹 종류 이름 (내부 이름). MythicMobs 가 없으면 null. */
public final class MythicHook {

    private boolean available;

    public void init() {
        available = Bukkit.getPluginManager().isPluginEnabled("MythicMobs");
    }

    public String mobType(Entity entity) {
        if (!available) return null;
        try {
            return Bridge.type(entity);
        } catch (Throwable t) {
            return null;
        }
    }

    /** MythicMobs 몹인데 설정 Type 과 실제 엔티티 종류가 다름 = 모델 · 스킬이 만든 보조 엔티티 */
    public boolean helper(Entity entity) {
        if (!available) return false;
        try {
            return Bridge.helper(entity);
        } catch (Throwable t) {
            return false;
        }
    }

    /** MythicMobs 몹 레벨 (없으면 0) */
    public int level(Entity entity) {
        if (!available) return 0;
        try {
            return Bridge.level(entity);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** MythicMobs 클래스는 여기서만 (없을 때 로딩 오류 방지) */
    private static final class Bridge {
        static String type(Entity entity) {
            Optional<ActiveMob> am = MythicBukkit.inst().getMobManager().getActiveMob(entity.getUniqueId());
            return am.map(m -> m.getMobType()).orElse(null);
        }

        static boolean helper(Entity entity) {
            ActiveMob am = MythicBukkit.inst().getMobManager().getActiveMob(entity.getUniqueId()).orElse(null);
            if (am == null) return false;
            String cfg = am.getType().getConfig().getString("Type");
            if (cfg == null || cfg.isBlank()) return false;
            try {
                return org.bukkit.entity.EntityType.valueOf(cfg.trim().toUpperCase(java.util.Locale.ROOT).replace(' ', '_')) != entity.getType();
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        static int level(Entity entity) {
            Optional<ActiveMob> am = MythicBukkit.inst().getMobManager().getActiveMob(entity.getUniqueId());
            return am.map(m -> (int) Math.floor(m.getLevel())).orElse(0);
        }
    }
}
