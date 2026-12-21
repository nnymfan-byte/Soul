package com.nymfan.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class SoulboundPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<UUID, Integer> souls = new HashMap<>();
    private final Map<UUID, Long> lastKill = new HashMap<>();
    private final Map<UUID, Long> lastStandDeadline = new HashMap<>();
    private final Map<UUID, UUID> lastStandMarkedBy = new HashMap<>();
    private final Set<UUID> lastStandFailed = new HashSet<>();
    private final Map<UUID, Long> protectionUntil = new HashMap<>();
    private final Map<UUID, Long> soulLockUntil = new HashMap<>();
    private final Map<UUID, Long> lastSecondWind = new HashMap<>();
    private final Map<UUID, Long> lastDash = new HashMap<>();
    private final Map<UUID, Long> lastSpecial = new HashMap<>();
    private final Set<UUID> airborne = new HashSet<>();
    private final Map<UUID, List<String>> passives = new HashMap<>();
    private final Map<UUID, Map<UUID, KillRecord>> killHistory = new HashMap<>();
    private final Set<UUID> pendingSecondWind = new HashSet<>();
    private final Set<UUID> bleedTicking = new HashSet<>();
    private NamespacedKey menuKey;

    private record KillRecord(int count, long time) {}

    @Override public void onEnable() {
        saveDefaultConfig();
        menuKey = new NamespacedKey(this, "passive");
        loadData();
        Objects.requireNonNull(getCommand("souls")).setExecutor(this);
        Objects.requireNonNull(getCommand("souls")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("souladmin")).setExecutor(this);
        Objects.requireNonNull(getCommand("souladmin")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        startTargetTask();
        startMaintenanceTask();
        getLogger().info("Soulbound enabled. Loaded " + souls.size() + " player profiles.");
    }

    @Override public void onDisable() { saveData(); }

    private int getSouls(UUID id) { return souls.getOrDefault(id, getConfig().getInt("starting-souls", 3)); }
    private int maxSouls() { return getConfig().getInt("maximum-souls", 8); }
    private boolean has(Player p, String passive) { return passives.getOrDefault(p.getUniqueId(), List.of()).contains(passive); }

    private void saveData() {
        var data = new org.bukkit.configuration.file.YamlConfiguration();
        for (UUID id : souls.keySet()) data.set("players." + id + ".souls", souls.get(id));
        for (UUID id : passives.keySet()) data.set("players." + id + ".passives", passives.get(id));
        for (UUID id : lastKill.keySet()) data.set("players." + id + ".last-kill", lastKill.get(id));
        for (UUID id : lastStandDeadline.keySet()) data.set("players." + id + ".last-stand-deadline", lastStandDeadline.get(id));
        for (UUID id : lastStandMarkedBy.keySet()) data.set("players." + id + ".last-stand-marked-by", lastStandMarkedBy.get(id).toString());
        for (UUID id : lastStandFailed) data.set("players." + id + ".last-stand-failed", true);
        for (UUID id : protectionUntil.keySet()) data.set("players." + id + ".protection-until", protectionUntil.get(id));
        for (UUID id : soulLockUntil.keySet()) data.set("players." + id + ".soul-lock-until", soulLockUntil.get(id));
        for (UUID killer : killHistory.keySet()) for (var entry : killHistory.get(killer).entrySet()) {
            String base = "kill-history." + killer + "." + entry.getKey();
            data.set(base + ".count", entry.getValue().count());
            data.set(base + ".time", entry.getValue().time());
        }
        try { data.save(new java.io.File(getDataFolder(), "players.yml")); }
        catch (Exception ex) { getLogger().severe("Could not save players.yml: " + ex.getMessage()); }
    }

    private void loadData() {
        var file = new java.io.File(getDataFolder(), "players.yml");
        if (!file.exists()) return;
        var data = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        var section = data.getConfigurationSection("players");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                souls.put(id, data.getInt("players." + key + ".souls", 3));
                passives.put(id, data.getStringList("players." + key + ".passives"));
                if (data.contains("players." + key + ".last-kill")) lastKill.put(id, data.getLong("players." + key + ".last-kill"));
                if (data.contains("players." + key + ".last-stand-deadline")) lastStandDeadline.put(id, data.getLong("players." + key + ".last-stand-deadline"));
                if (data.contains("players." + key + ".last-stand-marked-by")) lastStandMarkedBy.put(id, UUID.fromString(data.getString("players." + key + ".last-stand-marked-by")));
                if (data.getBoolean("players." + key + ".last-stand-failed", false)) lastStandFailed.add(id);
                if (data.contains("players." + key + ".protection-until")) protectionUntil.put(id, data.getLong("players." + key + ".protection-until"));
                if (data.contains("players." + key + ".soul-lock-until")) soulLockUntil.put(id, data.getLong("players." + key + ".soul-lock-until"));
            } catch (IllegalArgumentException ignored) {}
        }
        var history = data.getConfigurationSection("kill-history");
        if (history != null) for (String killerKey : history.getKeys(false)) try {
            UUID killer = UUID.fromString(killerKey);
            Map<UUID, KillRecord> records = new HashMap<>();
            var victims = history.getConfigurationSection(killerKey);
            if (victims != null) for (String victimKey : victims.getKeys(false)) try {
                UUID victim = UUID.fromString(victimKey);
                String base = "kill-history." + killerKey + "." + victimKey;
                records.put(victim, new KillRecord(data.getInt(base + ".count"), data.getLong(base + ".time")));
            } catch (IllegalArgumentException ignored) {}
            killHistory.put(killer, records);
        } catch (IllegalArgumentException ignored) {}
    }

    private void ensureProfile(Player p) {
        souls.putIfAbsent(p.getUniqueId(), getConfig().getInt("starting-souls", 3));
        lastKill.putIfAbsent(p.getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer(); ensureProfile(p);
        protectionUntil.put(p.getUniqueId(), System.currentTimeMillis() + getConfig().getLong("respawn-protection-seconds", 30) * 1000L);
        p.sendMessage(Component.text("Soulbound ", NamedTextColor.DARK_PURPLE).append(Component.text("• Âmes : " + getSouls(p.getUniqueId()) + "/" + maxSouls(), NamedTextColor.LIGHT_PURPLE)));
        if (getSouls(p.getUniqueId()) == 1 && lastStandDeadline.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) applyLastStand(p);
        if (lastStandFailed.contains(p.getUniqueId())) applyLastStandPenalty(p);
        applyComeback(p);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { saveData(); }

    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            protectionUntil.put(p.getUniqueId(), System.currentTimeMillis() + getConfig().getLong("respawn-protection-seconds", 30) * 1000L);
            soulLockUntil.put(p.getUniqueId(), System.currentTimeMillis() + getConfig().getLong("soul-lock-seconds", 600) * 1000L);
            if (getSouls(p.getUniqueId()) == 1 && lastStandDeadline.containsKey(p.getUniqueId())) applyLastStand(p);
            if (lastStandFailed.contains(p.getUniqueId())) applyLastStandPenalty(p);
            applyComeback(p);
        }, 1L);
    }

    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if (e.isCancelled() || e.getFinalDamage() <= 0 || !(e.getEntity() instanceof Player victim)) return;
        Player attacker = e.getDamager() instanceof Player p ? p :
                e.getDamager() instanceof org.bukkit.entity.Projectile projectile && projectile.getShooter() instanceof Player p ? p : null;
        long now = System.currentTimeMillis();
        if (protectionUntil.getOrDefault(victim.getUniqueId(), 0L) > now ||
            attacker != null && protectionUntil.getOrDefault(attacker.getUniqueId(), 0L) > now) { e.setCancelled(true); return; }
        if (attacker == null || attacker.equals(victim)) return;
        if (attacker.hasMetadata("soulbound_bleed_tick") || attacker.hasMetadata("soulbound_thorns")) return;
        if (isSafeZone(victim.getLocation()) || isSafeZone(attacker.getLocation())) { e.setCancelled(true); return; }
        if (has(victim, "dodge") && Math.random() < getConfig().getDouble("passives.dodge.chance", 0.12)) { e.setCancelled(true); victim.getWorld().spawnParticle(Particle.CLOUD, victim.getLocation(), 12, .4, .5, .4, .02); victim.sendMessage(Component.text("ESQUIVE !", NamedTextColor.AQUA)); return; }
        if (has(attacker, "execute") && victim.getHealth() <= getConfig().getDouble("passives.execute.health-threshold", 4.0) && cooldownReady(attacker, "execute", 8)) e.setDamage(e.getDamage() * getConfig().getDouble("passives.execute.multiplier", 1.5));
        if (has(attacker, "king_hunter") && getSouls(victim.getUniqueId()) > getSouls(attacker.getUniqueId())) e.setDamage(e.getDamage() * getConfig().getDouble("passives.king-hunter.multiplier", 1.15));
        if (has(attacker, "death_mark")) victim.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, true, false));
        if (has(attacker, "frenzy") && attacker.getHealth() <= attacker.getMaxHealth() * .5) e.setDamage(e.getDamage() * getConfig().getDouble("passives.frenzy.multiplier", 1.2));
        if (getSouls(victim.getUniqueId()) == 1 && lastStandDeadline.containsKey(victim.getUniqueId())) e.setDamage(e.getDamage() * getConfig().getDouble("last-stand.damage-multiplier", 1.15));
        if (has(victim, "thorns") && !attacker.hasMetadata("soulbound_thorns")) {
            attacker.setMetadata("soulbound_thorns", new org.bukkit.metadata.FixedMetadataValue(this, true));
            Bukkit.getScheduler().runTask(this, () -> {
                if (attacker.isOnline() && !attacker.isDead()) attacker.damage(getConfig().getDouble("passives.thorns.reflected-damage", 1.0), victim);
                attacker.removeMetadata("soulbound_thorns", this);
            });
        }
        if (has(attacker, "bleed") && !attacker.hasMetadata("soulbound_bleed_tick")) {
            double damage = getConfig().getDouble("passives.bleed.damage", 1.0);
            int duration = getConfig().getInt("passives.bleed.duration-seconds", 3);
            UUID victimId = victim.getUniqueId();
            if (bleedTicking.add(victimId)) new BukkitRunnable() { int ticks = 0; public void run() {
                if (!victim.isOnline() || victim.isDead() || ticks++ >= duration) { bleedTicking.remove(victimId); cancel(); return; }
                attacker.setMetadata("soulbound_bleed_tick", new org.bukkit.metadata.FixedMetadataValue(SoulboundPlugin.this, true));
                try { victim.damage(damage, attacker); }
                finally { attacker.removeMetadata("soulbound_bleed_tick", SoulboundPlugin.this); }
            }}.runTaskTimer(this, 20L, 20L);
        }
        if (has(attacker, "blood_pact") && cooldownReady(attacker, "blood_pact", 45)) { attacker.setHealth(Math.min(attacker.getMaxHealth(), attacker.getHealth() + 4)); e.setDamage(e.getDamage() * 1.15); }
        if (has(attacker, "lifesteal")) {
            double heal = getConfig().getDouble("passives.lifesteal.heal", 1.0);
            double max = Objects.requireNonNull(attacker.getAttribute(Attribute.MAX_HEALTH)).getValue();
            attacker.setHealth(Math.min(max, attacker.getHealth() + heal));
        }
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = getPlayerFinisher(victim);
        UUID v = victim.getUniqueId();
        int old = getSouls(v);
        long now = System.currentTimeMillis();
        boolean victimLocked = soulLockUntil.getOrDefault(v, 0L) > now;
        if (victimLocked) {
            victim.sendMessage(Component.text("Ton âme est verrouillée : aucune âme ne peut être perdue pendant cette protection.", NamedTextColor.AQUA));
            saveData();
            return;
        }
        if (killer != null && !killer.equals(victim)) {
            UUID k = killer.getUniqueId();
            Map<UUID, KillRecord> history = killHistory.computeIfAbsent(k, x -> new HashMap<>());
            KillRecord previous = history.get(v);
            long window = getConfig().getLong("anti-farm.repeat-kill-window-hours", 24) * 3_600_000L;
            int count = previous == null || now - previous.time() > window ? 1 : previous.count() + 1;
            history.put(v, new KillRecord(count, now));
            boolean farmBlocked = count > getConfig().getInt("anti-farm.max-kills-per-victim", 3);
            boolean killerLocked = soulLockUntil.getOrDefault(k, 0L) > now;
            boolean revenge = old == 1 && lastStandDeadline.getOrDefault(v, 0L) > now && k.equals(lastStandMarkedBy.get(v));
            int killerBefore = getSouls(k);

            if (old > 1) {
                souls.put(v, old - 1);
                removeLastPassive(v);
                if (getSouls(v) == 1 && !lastStandDeadline.containsKey(v) && !lastStandFailed.contains(v)) {
                    lastStandMarkedBy.put(v, k);
                    beginLastStand(victim);
                }
            } else souls.put(v, 1);

            int gained = 0;
            if (!victimLocked && !killerLocked && !farmBlocked) {
                if (revenge) gained = getConfig().getInt("last-stand.revenge-souls", 2);
                else {
                    gained = 1;
                    if (killerBefore < old) gained += getConfig().getInt("rewards.kill-higher-souls-bonus", 1);
                    if (old == 1) gained += getConfig().getInt("rewards.kill-one-soul-bonus", 1);
                }
                int actual = Math.min(maxSouls(), killerBefore + gained) - killerBefore;
                souls.put(k, killerBefore + actual);
                if (revenge) { lastStandDeadline.remove(v); lastStandMarkedBy.remove(v); }
                lastKill.put(k, now);
                lastStandDeadline.remove(k); lastStandMarkedBy.remove(k);
                killer.sendMessage(Component.text("+" + actual + " âme(s) ! Total : " + getSouls(k), NamedTextColor.GREEN));
                if (actual > 0) killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
                if (actual > 0 && has(killer, "bonus_steal")) {
                    List<String> victimChoices = passives.get(v);
                    List<String> killerChoices = passives.computeIfAbsent(k, x -> new ArrayList<>());
                    int slots = Math.max(0, getSouls(k) - 3);
                    if (cooldownReady(killer, "bonus_steal", 180) && victimChoices != null && !victimChoices.isEmpty()
                            && killerChoices.size() < slots && !killerChoices.contains(victimChoices.get(victimChoices.size() - 1))) {
                        String stolen = victimChoices.remove(victimChoices.size() - 1);
                        killerChoices.add(stolen);
                        killer.sendMessage(Component.text("BONUS STEAL : " + stolen, NamedTextColor.GOLD));
                        Player victimPlayer = Bukkit.getPlayer(v);
                        if (victimPlayer != null) victimPlayer.sendMessage(Component.text("Ton bonus " + stolen + " a été volé !", NamedTextColor.RED));
                    }
                }
            } else if (farmBlocked) killer.sendMessage(Component.text("Anti-farm : aucun gain sur ce joueur pour le moment.", NamedTextColor.RED));
            else if (victimLocked || killerLocked) killer.sendMessage(Component.text("Verrou d'âmes actif : aucun transfert pour ce kill.", NamedTextColor.RED));

            victim.sendMessage(Component.text("Tu as perdu une âme. Total : " + getSouls(v), NamedTextColor.RED));
            if (getSouls(v) == 1 && !lastStandDeadline.containsKey(v) && !lastStandFailed.contains(v)) beginLastStand(victim);
        } else {
            victim.sendMessage(Component.text("Mort PvE : aucune âme perdue. Total : " + getSouls(v), NamedTextColor.GREEN));
        }
        saveData();
    }

    private Player getPlayerFinisher(Player victim) {
        EntityDamageEvent lastDamage = victim.getLastDamageCause();
        if (!(lastDamage instanceof EntityDamageByEntityEvent damage)) return null;
        if (damage.getDamager() instanceof Player player) return player;
        if (damage.getDamager() instanceof org.bukkit.entity.Projectile projectile
                && projectile.getShooter() instanceof Player player) return player;
        return null;
    }

    private void beginLastStand(Player p) {
        if (lastStandDeadline.containsKey(p.getUniqueId()) || lastStandFailed.contains(p.getUniqueId())) return;
        long deadline = System.currentTimeMillis() + getConfig().getLong("last-stand-hours", 24) * 3_600_000L;
        lastStandDeadline.put(p.getUniqueId(), deadline);
        applyLastStand(p);
        long hours = getConfig().getLong("last-stand-hours", 24);
        p.sendMessage(Component.text("LAST STAND ! Tu n'as plus qu'une âme. Fais un kill dans les prochaines " + hours + " h ou tu perdras tes bonus et subiras une pénalité.", NamedTextColor.RED));
        Bukkit.broadcast(Component.text(p.getName() + " est en LAST STAND !", NamedTextColor.GOLD));
        saveData();
    }

    private void applyComeback(Player p) {
        if (getSouls(p.getUniqueId()) <= getConfig().getInt("comeback.low-soul-threshold", 2)) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 60 * 10, 0, true, false));
            if (getSouls(p.getUniqueId()) == 1) p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 10, 0, true, false));
        }
    }

    private boolean isSafeZone(Location l) {
        if (!getConfig().getBoolean("safe-spawn.enabled", true)) return false;
        String world = getConfig().getString("safe-spawn.world", "world");
        if (l.getWorld() == null || !l.getWorld().getName().equalsIgnoreCase(world)) return false;
        Location spawn = l.getWorld().getSpawnLocation();
        double centerX = getConfig().getBoolean("safe-spawn.use-world-spawn", true) ? spawn.getX() : getConfig().getDouble("safe-spawn.x", spawn.getX());
        double centerZ = getConfig().getBoolean("safe-spawn.use-world-spawn", true) ? spawn.getZ() : getConfig().getDouble("safe-spawn.z", spawn.getZ());
        double dx = l.getX() - centerX;
        double dz = l.getZ() - centerZ;
        double r = getConfig().getDouble("safe-spawn.radius", 100);
        return dx * dx + dz * dz <= r * r;
    }

    private boolean cooldownReady(Player p, String id, int seconds) {
        long now = System.currentTimeMillis(); String key = id + ":" + p.getUniqueId();
        long until = lastSpecial.getOrDefault(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)), 0L);
        if (until > now) return false;
        lastSpecial.put(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)), now + seconds * 1000L); return true;
    }

    private void applyLastStand(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60 * 60, getConfig().getInt("last-stand.speed-amplifier", 0), true, false));
    }

    private void applyLastStandPenalty(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 20 * 60 * 30, 0, true, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 60 * 5, 0, true, false));
    }

    private void removeLastPassive(UUID id) {
        List<String> list = new ArrayList<>(passives.getOrDefault(id, List.of()));
        if (!list.isEmpty()) { String removed = list.remove(list.size() - 1); passives.put(id, list);
            Player p = Bukkit.getPlayer(id); if (p != null) p.sendMessage(Component.text("Bonus perdu : " + removed, NamedTextColor.RED)); }
    }

    private void startTargetTask() {
        new BukkitRunnable() { public void run() {
            if (souls.isEmpty()) return;
            int highest = souls.values().stream().max(Integer::compareTo).orElse(0);
            List<UUID> leaders = souls.entrySet().stream().filter(x -> x.getValue() == highest).map(Map.Entry::getKey).toList();
            for (UUID id : leaders) {
                Player target = Bukkit.getPlayer(id); if (target == null) continue;
                target.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, target.getLocation().add(0, 1, 0), 8, .6, .8, .6, .01);
                Bukkit.broadcast(Component.text("CIBLE : " + target.getName() + " • " + highest + " âmes • " +
                        target.getWorld().getName() + " " + target.getLocation().getBlockX() + " " +
                        target.getLocation().getBlockY() + " " + target.getLocation().getBlockZ(), NamedTextColor.DARK_RED));
            }
        }}.runTaskTimer(this, 20L, getConfig().getLong("target-reveal-interval-seconds", 30) * 20L);
    }

    private void startMaintenanceTask() {
        new BukkitRunnable() { public void run() {
            long now = System.currentTimeMillis();
            for (UUID id : new ArrayList<>(lastStandDeadline.keySet())) {
                if (lastStandDeadline.get(id) <= now) {
                    Player p = Bukkit.getPlayer(id);
                    lastStandDeadline.remove(id); lastStandMarkedBy.remove(id); lastStandFailed.add(id); passives.remove(id);
                    if (p != null) {
                        p.sendMessage(Component.text("LAST STAND échoué : tous tes bonus sont perdus.", NamedTextColor.RED));
                        applyLastStandPenalty(p);
                    }
                }
            }
            if (getConfig().getBoolean("soul-decay.enabled", true)) {
                long inactive = getConfig().getLong("soul-decay.inactive-days", 3) * 86_400_000L;
                for (UUID id : new ArrayList<>(souls.keySet())) {
                    if (getSouls(id) > 1 && now - lastKill.getOrDefault(id, now) >= inactive) {
                        souls.put(id, getSouls(id) - 1); removeLastPassive(id); lastKill.put(id, now);
                        Player p = Bukkit.getPlayer(id); if (p != null) p.sendMessage(Component.text("Une âme s'est dissipée après ton inactivité.", NamedTextColor.RED));
                    }
                }
            }
            saveData();
        }}.runTaskTimer(this, 1200L, Math.max(1, getConfig().getLong("soul-decay.interval-hours", 24)) * 72000L);
    }

    private void openMenu(Player p) {
        ensureProfile(p);
        Inventory inv = Bukkit.createInventory(null, 54, Component.text("Âmes • Bonus", NamedTextColor.DARK_PURPLE));
        ItemStack info = item(Material.SOUL_LANTERN, "Âmes : " + getSouls(p.getUniqueId()) + "/" + maxSouls(), List.of("Chaque âme au-dessus de 3 débloque un choix.", "Tes bonus les plus récents partent en premier."));
        inv.setItem(4, info);
        String[] choices = {"lifesteal", "thorns", "second_wind", "bleed", "dash", "double_jump", "tracker", "death_mark", "execute", "king_hunter", "dodge", "frenzy", "blood_pact", "bonus_steal"};
        Material[] mats = {Material.GHAST_TEAR, Material.SHIELD, Material.GOLDEN_APPLE, Material.IRON_SWORD, Material.FEATHER, Material.RABBIT_FOOT, Material.COMPASS, Material.SPECTRAL_ARROW, Material.NETHERITE_SWORD, Material.TRIDENT, Material.TOTEM_OF_UNDYING, Material.BLAZE_POWDER, Material.GOLDEN_APPLE, Material.EMERALD};
        int slot = 10;
        for (int i=0;i<choices.length;i++) {
            String key = choices[i];
            inv.setItem(slot++, passiveItem(p, key, mats[i]));
        }
        p.openInventory(inv);
    }

    private ItemStack passiveItem(Player p, String key, Material mat) {
        String description = switch (key) {
            case "lifesteal" -> "Rend une partie des dégâts infligés en santé.";
            case "thorns" -> "Renvoie des dégâts à ton attaquant.";
            case "second_wind" -> "Évite un coup fatal et te soigne (recharge longue).";
            case "bleed" -> "Tes coups infligent des dégâts supplémentaires dans le temps.";
            case "dash" -> "Accroupis-toi en avançant pour effectuer une ruée.";
            case "double_jump" -> "Permet un second saut dans les airs.";
            case "tracker" -> "Utilise une boussole pour suivre le joueur en tête.";
            case "death_mark" -> "Révèle brièvement les ennemis que tu frappes.";
            case "execute" -> "Inflige plus de dégâts aux ennemis affaiblis.";
            case "king_hunter" -> "Inflige plus de dégâts aux joueurs ayant plus d'âmes.";
            case "dodge" -> "Chance d'esquiver une attaque.";
            case "frenzy" -> "Inflige plus de dégâts lorsque ta santé est basse.";
            case "blood_pact" -> "Soigne et renforce une attaque périodiquement.";
            case "bonus_steal" -> "Peut voler le dernier bonus d'un joueur éliminé.";
            default -> "Bonus passif Soulbound.";
        };
        List<String> lore = new ArrayList<>();
        lore.add(description);
        lore.add(has(p, key) ? "STATUT : DÉJÀ SÉLECTIONNÉ" : "Clique pour choisir ce bonus.");
        ItemStack stack = item(mat, key.replace('_',' ').toUpperCase(Locale.ROOT), lore);
        ItemMeta meta = stack.getItemMeta(); meta.getPersistentDataContainer().set(menuKey, PersistentDataType.STRING, key); stack.setItemMeta(meta); return stack;
    }
    private ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat); ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
        meta.lore(lore.stream().map(s -> Component.text(s, NamedTextColor.GRAY)).toList()); stack.setItemMeta(meta); return stack;
    }

    @EventHandler public void onTrackerUse(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!has(p, "tracker") || e.getItem() == null || e.getItem().getType() != Material.COMPASS) return;
        int highest = souls.values().stream().max(Integer::compareTo).orElse(0);
        Player target = Bukkit.getOnlinePlayers().stream()
                .filter(x -> !x.equals(p) && getSouls(x.getUniqueId()) == highest)
                .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(p.getLocation())))
                .orElse(null);
        if (target == null) { p.sendMessage(Component.text("Aucune cible connectée.", NamedTextColor.GRAY)); return; }
        if (p.getWorld().equals(target.getWorld())) {
            p.setCompassTarget(target.getLocation());
            p.sendMessage(Component.text("Boussole liée à la cible : " + target.getName(), NamedTextColor.AQUA));
        } else p.sendMessage(Component.text("La cible est dans une autre dimension : " + target.getWorld().getName(), NamedTextColor.RED));
        e.setCancelled(true);
    }

    @EventHandler public void onMenu(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || e.getView().title() == null ||
                !e.getView().title().equals(Component.text("Âmes • Bonus", NamedTextColor.DARK_PURPLE))) return;
        e.setCancelled(true);
        ItemStack clicked = e.getCurrentItem(); if (clicked == null || !clicked.hasItemMeta()) return;
        String key = clicked.getItemMeta().getPersistentDataContainer().get(menuKey, PersistentDataType.STRING);
        if (key == null) return;
        int unlocked = Math.max(0, getSouls(p.getUniqueId()) - 3);
        List<String> owned = passives.computeIfAbsent(p.getUniqueId(), x -> new ArrayList<>());
        if (unlocked <= owned.size()) { p.sendMessage(Component.text("Il te faut une âme supplémentaire pour débloquer un autre bonus.", NamedTextColor.RED)); return; }
        if (owned.contains(key)) { p.sendMessage(Component.text("Tu possèdes déjà ce bonus.", NamedTextColor.RED)); return; }
        owned.add(key); p.sendMessage(Component.text("Bonus débloqué : " + key, NamedTextColor.GREEN)); p.closeInventory(); saveData();
    }

    @EventHandler public void onToggleFlight(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!has(p, "double_jump")) return;
        e.setCancelled(true);
        p.setFlying(false);
        if (p.isOnGround()) return;
        if (!airborne.add(p.getUniqueId())) return;
        p.setAllowFlight(false);
        Vector velocity = p.getVelocity();
        velocity.setY(getConfig().getDouble("passives.double-jump.power", .75));
        p.setVelocity(velocity);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 16, .4, .2, .4, .03);
        p.playSound(p.getLocation(), Sound.ENTITY_BAT_TAKEOFF, .8f, 1.2f);
    }

    @EventHandler public void onGround(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (p.isOnGround() && has(p, "double_jump")) {
            airborne.remove(p.getUniqueId());
            p.setAllowFlight(true);
        }
        if (!has(p, "double_jump") && p.getAllowFlight() && !p.getGameMode().equals(GameMode.CREATIVE)
                && !p.getGameMode().equals(GameMode.SPECTATOR)) p.setAllowFlight(false);
    }

    @EventHandler public void onMove(PlayerMoveEvent e) {
        if (e.getTo() == null || e.getFrom().getBlockX() == e.getTo().getBlockX() &&
                e.getFrom().getBlockY() == e.getTo().getBlockY() && e.getFrom().getBlockZ() == e.getTo().getBlockZ()) return;
        Player p = e.getPlayer();
        if (has(p, "dash") && p.isSneaking() && p.isOnGround() && lastDash.getOrDefault(p.getUniqueId(), 0L) < System.currentTimeMillis()) {
            lastDash.put(p.getUniqueId(), System.currentTimeMillis() + getConfig().getLong("passives.dash.cooldown-seconds", 12) * 1000L);
            Vector direction = p.getLocation().getDirection().normalize().multiply(getConfig().getDouble("passives.dash.power", 1.4));
            direction.setY(.25); p.setVelocity(direction); p.getWorld().spawnParticle(Particle.SOUL, p.getLocation(), 18, .3, .2, .3, .02);
        }
    }

    @EventHandler public void onDamageByPlayer(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.isCancelled() || e.getFinalDamage() < p.getHealth()) return;
        if (has(p, "second_wind")) {
            long now = System.currentTimeMillis();
            if (lastSecondWind.getOrDefault(p.getUniqueId(), 0L) <= now) {
                e.setCancelled(true); p.setHealth(Math.min(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue(),
                        p.getHealth() + getConfig().getDouble("passives.second-wind.heal", 4.0)));
                lastSecondWind.put(p.getUniqueId(), now + getConfig().getLong("passives.second-wind.cooldown-seconds", 300) * 1000L);
                p.sendMessage(Component.text("SECOND WIND !", NamedTextColor.GREEN));
            }
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("souls")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Cette commande doit être utilisée en jeu."); return true; }
            if (args.length > 0 && args[0].equalsIgnoreCase("top")) {
                souls.entrySet().stream().sorted(Map.Entry.<UUID,Integer>comparingByValue().reversed()).limit(10).forEach(entry -> {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(entry.getKey());
                    p.sendMessage(Component.text(op.getName() + " : " + entry.getValue() + " âmes", NamedTextColor.LIGHT_PURPLE));
                }); return true;
            }
            if (args.length > 0 && args[0].equalsIgnoreCase("info")) {
                p.sendMessage(Component.text("Âmes : " + getSouls(p.getUniqueId()) + "/" + maxSouls(), NamedTextColor.LIGHT_PURPLE));
                p.sendMessage(Component.text("Bonus : " + String.join(", ", passives.getOrDefault(p.getUniqueId(), List.of())), NamedTextColor.GRAY));
                Long deadline = lastStandDeadline.get(p.getUniqueId());
                if (deadline != null && deadline > System.currentTimeMillis()) p.sendMessage(Component.text("Last Stand : " + Math.max(0, (deadline-System.currentTimeMillis())/3600000) + " h restantes", NamedTextColor.RED));
                else if (lastStandFailed.contains(p.getUniqueId())) p.sendMessage(Component.text("Last Stand échoué : pénalité active.", NamedTextColor.RED));
                return true;
            }
            openMenu(p); return true;
        }
        if (command.getName().equalsIgnoreCase("souladmin")) {
            if (!sender.hasPermission("soulbound.admin")) { sender.sendMessage("Permission refusée."); return true; }
            if (args.length < 2) return false;
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("Joueur introuvable ou hors ligne."); return true; }
            ensureProfile(target);
            if (args[0].equalsIgnoreCase("reset")) { souls.put(target.getUniqueId(), getConfig().getInt("starting-souls", 3)); passives.remove(target.getUniqueId()); lastStandDeadline.remove(target.getUniqueId()); lastStandMarkedBy.remove(target.getUniqueId()); lastStandFailed.remove(target.getUniqueId()); }
            else if (args.length >= 3) {
                int amount; try { amount = Integer.parseInt(args[2]); } catch (NumberFormatException ex) { sender.sendMessage("Nombre invalide."); return true; }
                if (args[0].equalsIgnoreCase("set")) souls.put(target.getUniqueId(), Math.max(1, Math.min(maxSouls(), amount)));
                else if (args[0].equalsIgnoreCase("add")) souls.put(target.getUniqueId(), Math.max(1, Math.min(maxSouls(), getSouls(target.getUniqueId()) + amount)));
                else return false;
            } else return false;
            saveData(); sender.sendMessage("Âmes de " + target.getName() + " : " + getSouls(target.getUniqueId())); return true;
        }
        return false;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("souls") && args.length == 1) return List.of("top", "info");
        if (command.getName().equalsIgnoreCase("souladmin")) {
            if (args.length == 1) return List.of("set", "add", "reset");
            if (args.length == 2) return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        }
        return List.of();
    }
}