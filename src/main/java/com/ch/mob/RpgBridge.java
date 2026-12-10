package com.ch.mob;

import com.ch.rpgcore.CHRPGCore;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * CH-RPGcore 클라 모드와 통신 (CH-RPGcore 가 있을 때만).
 * 모드 사용자에게는 몹 정보를 보내 모드가 이름·레벨·체력바를 직접 그리게 해요.
 */
public final class RpgBridge {

    private boolean available;

    public void init() {
        available = Bukkit.getPluginManager().isPluginEnabled("CH-RPGcore");
    }

    public boolean modded(Player p) {
        if (!available) return false;
        try {
            return Inner.modded(p);
        } catch (Throwable t) {
            return false;
        }
    }

    public void send(Player p, String msg) {
        if (!available) return;
        try {
            Inner.send(p, msg);
        } catch (Throwable ignored) {
        }
    }

    private static final class Inner {
        static boolean modded(Player p) {
            CHRPGCore core = CHRPGCore.get();
            return core != null && core.clientChannel().isModded(p);
        }

        static void send(Player p, String msg) {
            CHRPGCore core = CHRPGCore.get();
            if (core != null) core.clientChannel().send(p, msg);
        }
    }
}
