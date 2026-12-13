package com.ch.mob;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/** CH-MOB: 몬스터 시스템 (1단계: 머리 위 이름표 + 체력바, 레이드 제외, ModelEngine 지원). */
public final class CHMob extends JavaPlugin implements TabExecutor {

    private final MythicHook mythic = new MythicHook();
    private final ModelEngineHook modelEngine = new ModelEngineHook();
    private final RpgBridge rpg = new RpgBridge();
    private Nameplates nameplates;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        nameplates = new Nameplates(this);
        nameplates.loadConfig();
        getServer().getPluginManager().registerEvents(nameplates, this);
        var cmd = getCommand("chmob");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        // 다른 플러그인(MythicMobs·ModelEngine)이 다 켜진 뒤 연결하고 시작
        Bukkit.getScheduler().runTask(this, () -> {
            mythic.init();
            modelEngine.init();
            rpg.init();
            getLogger().info("MythicMobs " + (Bukkit.getPluginManager().isPluginEnabled("MythicMobs") ? "연동" : "없음")
                    + " / ModelEngine " + (modelEngine.available() ? "연동" : "없음"));
            nameplates.start();
        });
    }

    @Override
    public void onDisable() {
        if (nameplates != null) nameplates.stop();
    }

    public MythicHook mythic() { return mythic; }
    public ModelEngineHook modelEngine() { return modelEngine; }
    public RpgBridge rpg() { return rpg; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0];
        switch (sub) {
            case "리로드", "reload" -> {
                reloadConfig();
                nameplates.stop();
                nameplates.loadConfig();
                modelEngine.init();
                mythic.init();
                nameplates.start();
                sender.sendMessage("§6[몹] §a설정을 다시 불러왔어요. (이름표는 몇 초 안에 다시 붙어요)");
            }
            case "확인", "check" -> {
                if (sender instanceof org.bukkit.entity.Player p) nameplates.inspect(p).forEach(l -> sender.sendMessage("§6[몹] " + l));
            }
            case "정보", "info" -> sender.sendMessage("§6[몹] §f이름표 " + nameplates.count() + "개 표시 중 · ModelEngine "
                    + (modelEngine.available() ? "§a연동" : "§7없음"));
            default -> sender.sendMessage("§6[몹] §7/몹관리 리로드 | 정보 | 확인   §8(레이드 제외: 몹에 '레이드' 태그 또는 config 의 mythic-mobs)");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 ? List.of("리로드", "정보", "확인") : List.of();
    }
}
