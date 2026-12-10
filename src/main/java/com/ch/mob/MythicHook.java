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

        static int level(Entity entity) {
            Optional<ActiveMob> am = MythicBukkit.inst().getMobManager().getActiveMob(entity.getUniqueId());
            return am.map(m -> (int) Math.floor(m.getLevel())).orElse(0);
        }
    }
}
