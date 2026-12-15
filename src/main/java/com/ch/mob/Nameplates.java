package com.ch.mob;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

/**
 * 몬스터 머리 위 이름표 + 체력바.
 * 몹 위에 글자 표시 엔티티(TextDisplay)를 태워서 몹을 따라다녀요. (모드 없이도 보여요)
 * ModelEngine 모델이면 모델 키만큼 위로 올려요.
 * 저장되지 않는 엔티티라 서버를 꺼도 남지 않아요.
 */
public final class Nameplates implements Listener {

    private static final LegacyComponentSerializer AMP = LegacyComponentSerializer.legacyAmpersand();

    private final CHMob plugin;
    private final Map<UUID, TextDisplay> plates = new HashMap<>();
    private final Map<UUID, String> lastText = new HashMap<>();
    private final Map<UUID, Float> lastOffset = new HashMap<>();
    private BukkitTask updateTask, scanTask, posTask;
    /** ModelEngine 모델 몹 (모드 화면에선 원래 몸이 안 보여서 위치를 따로 보내요) */
    private final Set<UUID> modelMobs = new HashSet<>();
    private final Map<UUID, Map<Integer, String>> sentPos = new HashMap<>();
    /** 모드 사용자에게 보낸 마지막 몹 정보 (같으면 안 보냄): 플레이어 -> (몹 id -> 메시지) */
    private final Map<UUID, Map<Integer, String>> sentToModded = new HashMap<>();
    private static final double MOD_RANGE = 48;
    /** 몹 UUID -> 엔티티 번호 (몹이 사라진 뒤에도 모드에 지우라고 알려야 해서) */
    private final Map<UUID, Integer> entityIds = new HashMap<>();

    // 설정
    private boolean enabled, hostileOnly, gradient, shadow, hideFull, hideVanillaName, vanillaBosses;
    private Set<String> worlds = new HashSet<>();
    private List<String> lines = List.of();
    private int barLength;
    private String barChar, barFull, barEmpty;
    private float offset, viewRange;
    private Color background;
    private Set<String> excludeTags = new HashSet<>();
    private Set<String> excludeMythic = new HashSet<>();

    public Nameplates(CHMob plugin) {
        this.plugin = plugin;
    }

    public void loadConfig() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("nameplate");
        if (c == null) c = plugin.getConfig().createSection("nameplate");
        enabled = c.getBoolean("enabled", true);
        hostileOnly = !"all".equalsIgnoreCase(c.getString("targets", "hostile"));
        worlds = new HashSet<>(c.getStringList("worlds"));
        lines = c.getStringList("lines");
        if (lines.isEmpty()) lines = List.of("{name}", "{bar} &f{hp}&7/&f{max}");
        barLength = Math.max(1, c.getInt("bar.length", 20));
        barChar = c.getString("bar.char", "|");
        barFull = c.getString("bar.full", "&c");
        barEmpty = c.getString("bar.empty", "&8");
        gradient = c.getBoolean("bar.gradient", true);
        offset = (float) c.getDouble("offset", 0.3);
        viewRange = (float) Math.max(0.05, c.getDouble("view-distance", 24) / 64.0);
        try {
            background = Color.fromARGB((int) Long.parseLong(c.getString("background", "40000000"), 16));
        } catch (NumberFormatException e) {
            background = Color.fromARGB(0x40000000);
        }
        shadow = c.getBoolean("shadow", true);
        hideFull = c.getBoolean("hide-at-full-health", false);
        hideVanillaName = c.getBoolean("hide-vanilla-name", true);

        excludeTags = new HashSet<>();
        for (String t : plugin.getConfig().getStringList("exclude.tags")) excludeTags.add(t.toLowerCase(Locale.ROOT));
        excludeMythic = new HashSet<>();
        for (String t : plugin.getConfig().getStringList("exclude.mythic-mobs")) excludeMythic.add(t.toLowerCase(Locale.ROOT));
        vanillaBosses = plugin.getConfig().getBoolean("exclude.vanilla-bosses", true);
    }

    public void start() {
        stop();
        if (!enabled) return;
        // 1초마다 체력·높이 갱신, 5초마다 새 몹 찾기
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 20L, 20L);
        scanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::scanAll, 40L, 100L);
        posTask = Bukkit.getScheduler().runTaskTimer(plugin, this::sendPositions, 20L, 2L);
    }

    public void stop() {
        if (updateTask != null) updateTask.cancel();
        if (scanTask != null) scanTask.cancel();
        if (posTask != null) posTask.cancel();
        updateTask = scanTask = posTask = null;
        modelMobs.clear();
        for (TextDisplay d : plates.values()) if (d.isValid()) d.remove();
        plates.clear();
        lastText.clear();
        lastOffset.clear();
    }

    // ── 대상 판정 ─────────────────────────────────────────────────────

    private static final org.bukkit.NamespacedKey CHPLAY_WORKER = new org.bukkit.NamespacedKey("ch-play", "worker");
    private static final org.bukkit.NamespacedKey CHPLAY_MODEL = new org.bukkit.NamespacedKey("ch-play", "station_model");
    private static final org.bukkit.NamespacedKey CHPLAY_MOUNT = new org.bukkit.NamespacedKey("ch-play", "mount");
    private static final org.bukkit.NamespacedKey CHPLAY_PAL_NAME = new org.bukkit.NamespacedKey("ch-play", "pal_name");
    private static final org.bukkit.NamespacedKey CHPLAY_DESPAWN = new org.bukkit.NamespacedKey("ch-play", "despawn_at");

    /** CH-Play 야생 펠이면 "이름 (소멸까지 m:ss)" (&색코드), 아니면 null */
    private static String palTitle(LivingEntity e) {
        var pdc = e.getPersistentDataContainer();
        String name = pdc.get(CHPLAY_PAL_NAME, org.bukkit.persistence.PersistentDataType.STRING);
        if (name == null) return null;
        Long at = pdc.get(CHPLAY_DESPAWN, org.bukkit.persistence.PersistentDataType.LONG);
        if (at == null) return name;
        long left = Math.max(0, (at - System.currentTimeMillis() + 999) / 1000);
        String color = left <= 30 ? "&c" : left <= 60 ? "&e" : "&7";
        return name + " " + color + "⏳" + (left / 60) + ":" + String.format(Locale.ROOT, "%02d", left % 60);
    }

    public boolean eligible(LivingEntity e) {
        if (!enabled || e.isDead() || !e.isValid()) return false;
        if (e instanceof Player || e instanceof ArmorStand) return false;
        // CH-Play 의 일하는 펠 · 작업장 모델 · 탑승 중인 펠은 빼요
        var pdc = e.getPersistentDataContainer();
        if (pdc.has(CHPLAY_WORKER) || pdc.has(CHPLAY_MODEL) || pdc.has(CHPLAY_MOUNT)) return false;
        if (!worlds.isEmpty() && !worlds.contains(e.getWorld().getName())) return false;
        // 모델 · 스킬이 만든 보조 엔티티 (투명 좀벌레 등) 는 빼요
        if (plugin.mythic().helper(e)) return false;
        // 야생 펠(CH-Play)은 targets: hostile 이어도 항상 붙여요
        if (hostileOnly && !(e instanceof Enemy) && !pdc.has(CHPLAY_PAL_NAME)) return false;
        if (vanillaBosses && (e instanceof Wither || e instanceof EnderDragon)) return false;
        for (String tag : e.getScoreboardTags()) {
            if (excludeTags.contains(tag.toLowerCase(Locale.ROOT))) return false;
        }
        if (!excludeMythic.isEmpty()) {
            String type = plugin.mythic().mobType(e);
            if (type != null && excludeMythic.contains(type.toLowerCase(Locale.ROOT))) return false;
        }
        return !questNpc(e);
    }

    private static java.lang.reflect.Method questIsNpc;
    private static boolean questChecked;

    /** CH-Quest 의 NPC 몹이면 이름표 없음 */
    private static boolean questNpc(org.bukkit.entity.Entity e) {
        if (!questChecked) {
            questChecked = true;
            try {
                org.bukkit.plugin.Plugin q = Bukkit.getPluginManager().getPlugin("CH-Quest");
                if (q != null) questIsNpc = q.getClass().getMethod("isNpc", org.bukkit.entity.Entity.class);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                questIsNpc = null;
            }
        }
        if (questIsNpc == null) return false;
        try {
            return Boolean.TRUE.equals(questIsNpc.invoke(null, e));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    // ── 붙이기 / 떼기 ─────────────────────────────────────────────────

    private void attach(LivingEntity e) {
        if (plates.containsKey(e.getUniqueId()) || !eligible(e)) return;
        TextDisplay d = e.getWorld().spawn(e.getLocation(), TextDisplay.class, td -> {
            td.setPersistent(false);
            td.setBillboard(Display.Billboard.CENTER);
            td.setAlignment(TextDisplay.TextAlignment.CENTER);
            td.setShadowed(shadow);
            td.setSeeThrough(false);
            td.setDefaultBackground(false);
            td.setBackgroundColor(background);
            td.setViewRange(viewRange);
            td.setLineWidth(300);
            td.addScoreboardTag("chmob_plate");
        });
        e.addPassenger(d);
        if (hideVanillaName) e.setCustomNameVisible(false);
        plates.put(e.getUniqueId(), d);
        entityIds.put(e.getUniqueId(), e.getEntityId());
        // 모드 사용자에게는 글자 이름표를 숨겨요 (모드가 직접 그려요)
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.rpg().modded(p)) p.hideEntity(plugin, d);
        }
        update(e);
    }

    private void detach(UUID id) {
        TextDisplay d = plates.get(id);
        if (d != null) {
            Integer boxed = entityIds.get(id);
            int entityId = boxed == null ? -1 : boxed;
            if (entityId != -1) {
                for (Map<Integer, String> m : sentPos.values()) m.remove(entityId);
                for (Map.Entry<UUID, Map<Integer, String>> en : sentToModded.entrySet()) {
                    if (en.getValue().remove(entityId) != null) {
                        Player p = Bukkit.getPlayer(en.getKey());
                        if (p != null) plugin.rpg().send(p, "mobx|" + entityId);
                    }
                }
            }
        }
        modelMobs.remove(id);
        d = plates.remove(id);
        entityIds.remove(id);
        lastText.remove(id);
        lastOffset.remove(id);
        if (d != null && d.isValid()) {
            // 청크가 내려가는 중엔 바로 지우면 Paper 가 경고를 띄워요 -> 다음 틱에 지우기
            // (이름표는 저장 안 되는 엔티티라 청크와 같이 사라져도 괜찮아요)
            TextDisplay plate = d;
            if (!plugin.isEnabled()) plate.remove();
            else Bukkit.getScheduler().runTask(plugin, () -> {
                if (plate.isValid()) plate.remove();
            });
        }
    }

    // ── 갱신 ──────────────────────────────────────────────────────────

    private void update(LivingEntity e) {
        TextDisplay d = plates.get(e.getUniqueId());
        if (d == null) return;
        if (!d.isValid()) {
            plates.remove(e.getUniqueId());
            return;
        }
        if (!eligible(e)) { // 나중에 레이드 태그가 붙었거나 조건이 바뀐 경우
            detach(e.getUniqueId());
            return;
        }
        // 무언가에 의해 내려졌으면 다시 태우기
        if (!e.getPassengers().contains(d)) e.addPassenger(d);

        // 높이: ModelEngine 모델이면 모델 키 기준
        double model = plugin.modelEngine().modelHeight(e);
        if (model > 0 || palTitle(e) != null) modelMobs.add(e.getUniqueId()); // 모델 몹 · 야생 펠은 위치도 보내요
        else modelMobs.remove(e.getUniqueId());
        float y = offset + (model > 0 ? (float) (model - e.getHeight()) : 0f);
        Float prevY = lastOffset.get(e.getUniqueId());
        if (prevY == null || Math.abs(prevY - y) > 0.01f) {
            d.setTransformation(new Transformation(new Vector3f(0, y, 0), new AxisAngle4f(),
                    new Vector3f(1, 1, 1), new AxisAngle4f()));
            lastOffset.put(e.getUniqueId(), y);
        }

        double hp = Math.max(0, e.getHealth() + e.getAbsorptionAmount());
        double max = Math.max(1, e.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null
                ? e.getHealth() : e.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        Component text = (hideFull && hp >= max) ? Component.empty() : build(e, hp, max);
        String key = AMP.serialize(text);
        if (!key.equals(lastText.get(e.getUniqueId()))) {
            d.text(text);
            lastText.put(e.getUniqueId(), key);
        }
        sendToModded(e, hp, max, model > 0 ? model : e.getHeight());
    }

    /**
     * 모드 사용자에게 몹 정보 전송 (48블록 안, 바뀐 것만)
     *   mob|<엔티티번호>|<체력>|<최대>|<레벨>|<머리 높이>|<이름(§색)>
     */
    /** 이름 맨 앞의 [Lv.10] / [Lv 10] / [LV10] (앞뒤 색코드 포함) */
    private static final java.util.regex.Pattern LV_PREFIX = java.util.regex.Pattern.compile(
            "^((?:§[0-9a-fk-orx])*)\\s*\\[\\s*lv\\.?\\s*(\\d+)\\s*\\]\\s*",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private void sendToModded(LivingEntity e, double hp, double max, double height) {
        String pal = palTitle(e);
        String name = pal != null
                ? net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(AMP.deserialize(pal)).replace("|", "")
                : e.customName() == null ? ""
                : net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                        .serialize(e.customName()).replace("|", "");
        // 이름 앞 "[Lv.10]" 은 떼어서 레벨로 사용 (모드 화면에선 Lv 가 체력바 왼쪽에 따로 나옴)
        int level = plugin.mythic().level(e);
        java.util.regex.Matcher m = LV_PREFIX.matcher(name);
        if (m.find()) {
            try { level = Integer.parseInt(m.group(2)); } catch (NumberFormatException ignored) { }
            name = name.substring(m.end()).replaceFirst("^((?:§[0-9a-fk-orx])*)\\s+", "$1");
        }
        String msg = "mob|" + e.getEntityId() + "|" + String.format(Locale.ROOT, "%.1f", hp) + "|"
                + String.format(Locale.ROOT, "%.1f", max) + "|" + level + "|"
                + String.format(Locale.ROOT, "%.2f", height) + "|" + name;
        double r2 = MOD_RANGE * MOD_RANGE;
        for (Player p : e.getWorld().getPlayers()) {
            if (!plugin.rpg().modded(p)) continue;
            Map<Integer, String> sent = sentToModded.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
            if (p.getLocation().distanceSquared(e.getLocation()) > r2) {
                sent.remove(e.getEntityId()); // 다시 가까워지면 새로 보내게
                continue;
            }
            // 글자 이름표는 모드 사용자에게 숨기기 (모드가 직접 그려요)
            TextDisplay d = plates.get(e.getUniqueId());
            if (d != null && p.canSee(d)) p.hideEntity(plugin, d);
            if (msg.equals(sent.get(e.getEntityId()))) continue;
            sent.put(e.getEntityId(), msg);
            plugin.rpg().send(p, msg);
        }
    }

    /**
     * 모델 몹 위치 (2틱마다, 바뀐 것만): mobp|<엔티티번호>|x|y|z
     * ModelEngine 은 원래 몸을 클라에 안 보내서 모드가 몹을 못 찾아요 -> 위치로 그려요
     */
    private int posTicks;

    private void sendPositions() {
        if (modelMobs.isEmpty()) return;
        // 2초마다 가만히 있는 몹 위치도 다시 보내요 (안 움직이는 펠 체력바가 사라지지 않게)
        if ((posTicks += 2) >= 40) {
            posTicks = 0;
            sentPos.clear();
        }
        double r2 = MOD_RANGE * MOD_RANGE;
        for (UUID id : new ArrayList<>(modelMobs)) {
            if (!(Bukkit.getEntity(id) instanceof LivingEntity e) || !e.isValid()) continue;
            org.bukkit.Location l = e.getLocation();
            String msg = "mobp|" + e.getEntityId() + "|" + String.format(Locale.ROOT, "%.2f|%.2f|%.2f", l.getX(), l.getY(), l.getZ());
            for (Player p : e.getWorld().getPlayers()) {
                if (!plugin.rpg().modded(p)) continue;
                Map<Integer, String> sent = sentPos.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
                if (p.getLocation().distanceSquared(l) > r2) {
                    sent.remove(e.getEntityId());
                    continue;
                }
                if (msg.equals(sent.get(e.getEntityId()))) continue;
                sent.put(e.getEntityId(), msg);
                plugin.rpg().send(p, msg);
            }
        }
    }

    /** 나간 플레이어 정리 */
    public void forgetPlayer(UUID id) {
        sentPos.remove(id);
        sentToModded.remove(id);
    }

    private Component build(LivingEntity e, double hp, double max) {
        String pal = palTitle(e);
        Component name = pal != null ? AMP.deserialize(pal)
                : e.customName() != null ? e.customName() : Component.translatable(e.getType().translationKey());
        double ratio = Math.min(1, hp / max);
        int filled = (int) Math.round(barLength * ratio);
        if (hp > 0 && filled == 0) filled = 1;
        String fullColor = gradient ? (ratio >= 0.5 ? "&a" : ratio >= 0.2 ? "&e" : "&c") : barFull;
        String bar = fullColor + barChar.repeat(filled) + barEmpty + barChar.repeat(barLength - filled);
        String hpText = String.format(Locale.ROOT, "%,d", (long) Math.ceil(hp));
        String maxText = String.format(Locale.ROOT, "%,d", Math.round(max));
        String pct = String.valueOf(Math.round(ratio * 100));

        Component out = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) out = out.append(Component.newline());
            String line = lines.get(i).replace("{bar}", bar).replace("{hp}", hpText)
                    .replace("{max}", maxText).replace("{percent}", pct);
            String[] parts = line.split("\\{name\\}", -1);
            for (int j = 0; j < parts.length; j++) {
                if (j > 0) out = out.append(name);
                if (!parts[j].isEmpty()) out = out.append(AMP.deserialize(parts[j]));
            }
        }
        return out;
    }

    private void updateAll() {
        List<UUID> gone = new ArrayList<>();
        for (Map.Entry<UUID, TextDisplay> en : plates.entrySet()) {
            Entity e = Bukkit.getEntity(en.getKey());
            if (!(e instanceof LivingEntity le) || !le.isValid()) gone.add(en.getKey());
        }
        gone.forEach(this::detach);
        for (UUID id : new ArrayList<>(plates.keySet())) {
            if (Bukkit.getEntity(id) instanceof LivingEntity le) update(le);
        }
    }

    private void scanAll() {
        // 나중에 퀘스트 NPC 로 등록된 몹은 이름표 떼기
        for (UUID id : new ArrayList<>(plates.keySet())) {
            if (Bukkit.getEntity(id) instanceof LivingEntity le && questNpc(le)) detach(id);
        }
        // 주인 없는 글자 이름표 지우기 (예전 버전 · 서버 꺼짐 등으로 남은 것)
        Set<TextDisplay> mine = new HashSet<>(plates.values());
        for (World w : Bukkit.getWorlds()) {
            for (TextDisplay td : w.getEntitiesByClass(TextDisplay.class)) {
                if (td.getScoreboardTags().contains("chmob_plate") && !mine.contains(td)) td.remove();
            }
        }
        // 모드 사용자에게 글자 이름표 숨기기 (다시 접속한 경우 등)
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!plugin.rpg().modded(p)) continue;
            for (TextDisplay td : mine) if (td.isValid() && p.canSee(td)) p.hideEntity(plugin, td);
        }
        for (World w : Bukkit.getWorlds()) {
            if (!worlds.isEmpty() && !worlds.contains(w.getName())) continue;
            for (LivingEntity e : w.getLivingEntities()) {
                if (!plates.containsKey(e.getUniqueId())) attach(e);
            }
        }
    }

    // ── 이벤트 ────────────────────────────────────────────────────────

    /** MythicMobs·ModelEngine 이 이름·모델을 붙일 시간을 주고 2틱 뒤에 붙여요. */
    private void attachLater(LivingEntity e) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (e.isValid()) attach(e);
        }, 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (enabled) attachLater(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(EntitiesLoadEvent e) {
        if (!enabled) return;
        for (Entity en : e.getEntities()) if (en instanceof LivingEntity le) attachLater(le);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof LivingEntity le && plates.containsKey(le.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (le.isValid() && !le.isDead()) update(le);
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof LivingEntity le && plates.containsKey(le.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (le.isValid()) update(le);
            });
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        forgetPlayer(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        detach(e.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveFromWorldEvent e) {
        Entity en = e.getEntity();
        if (plates.containsKey(en.getUniqueId())) {
            detach(en.getUniqueId());
        } else if (en instanceof TextDisplay && en.getScoreboardTags().contains("chmob_plate")) {
            plates.values().removeIf(d -> d.equals(en));
        }
    }

    /** /몹관리 확인: 가까운 몹 상태 */
    public List<String> inspect(Player p) {
        List<String> out = new ArrayList<>();
        LivingEntity best = null;
        double bd = 100;
        for (Entity en : p.getNearbyEntities(10, 6, 10)) {
            if (!(en instanceof LivingEntity le) || en instanceof Player || en instanceof ArmorStand) continue;
            double d = en.getLocation().distanceSquared(p.getLocation());
            if (d < bd) {
                bd = d;
                best = le;
            }
        }
        out.add("§7모드 사용자: " + (plugin.rpg().modded(p) ? "§a예" : "§c아니요 (모드 연결 안 됨)"));
        out.add("§7설정: targets=" + (hostileOnly ? "§chostile" : "§aall") + " §7worlds=" + worlds + " §7지금 월드=" + p.getWorld().getName());
        if (best == null) {
            out.add("§c10칸 안에 몹이 없어요");
            return out;
        }
        TextDisplay d = plates.get(best.getUniqueId());
        out.add("§7몹: §f" + best.getType() + " §7미식몹: §f" + plugin.mythic().mobType(best) + " §7번호: §f" + best.getEntityId());
        out.add("§7펠 이름: §f" + palTitle(best) + " §7모델 높이: §f" + String.format(Locale.ROOT, "%.2f", plugin.modelEngine().modelHeight(best)));
        out.add("§7대상 맞음: " + (eligible(best) ? "§a예" : "§c아니요") + " §7이름표: " + (d == null ? "§c없음" : d.isValid() ? "§a있음" : "§c깨짐")
                + " §7위치전송: " + (modelMobs.contains(best.getUniqueId()) ? "§a예" : "§7아니요")
                + (d != null ? " §7나한테 글자보임: " + (p.canSee(d) ? "§e예" : "§a아니요") : ""));
        // 32칸 안의 이름표 붙은 몹 전부
        int n = 0;
        for (Entity en : p.getNearbyEntities(32, 16, 32)) {
            if (!(en instanceof LivingEntity le) || !plates.containsKey(le.getUniqueId())) continue;
            if (++n > 12) break;
            out.add("§8- §f#" + le.getEntityId() + " " + le.getType() + " §7" + plugin.mythic().mobType(le)
                    + " §7거리 " + String.format(Locale.ROOT, "%.1f", le.getLocation().distance(p.getLocation()))
                    + (le.isInvisible() ? " §c투명" : "") + (palTitle(le) != null ? " §d펠" : ""));
        }
        out.add("§7이름표 붙은 몹 (32칸): §f" + n);
        return out;
    }

    public int count() {
        return plates.size();
    }
}
