package com.franix.gravigun;

import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class GraviGunPlugin extends JavaPlugin implements Listener {

    private NamespacedKey graviGunKey;
    private final Map<UUID, UUID> capturedPlayers = new HashMap<>();
    private final Map<UUID, Long> fallDamageImmunity = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        graviGunKey = new NamespacedKey(this, "is_gravi_gun");
        getServer().getPluginManager().registerEvents(this, this);
        new CaptureTask().runTaskTimer(this, 1L, 1L);
        getLogger().info("§b§l[GraviGun] §aПлагин активирован!");
    }

    @Override
    public void onDisable() {
        for (UUID capturedId : capturedPlayers.keySet()) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) {
                fallDamageImmunity.put(capturedId, System.currentTimeMillis() + 3000L);
            }
        }
        capturedPlayers.clear();
        getLogger().info("§b§l[GraviGun] §cПлагин деактивирован!");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cТолько игроки могут использовать эту команду!");
            return true;
        }

        if (!player.hasPermission("gravgun.use")) {
            player.sendMessage("§cУ вас нет прав для использования пушки!");
            return true;
        }

        ItemStack gun = createGraviGun();
        player.getInventory().addItem(gun);
        player.sendMessage("§b§l[Грави-пушка] §aВы получили гравитационную пушку!");
        player.sendMessage("§7• Наведитесь на игрока и нажмите §eЛКМ §7для захвата");
        player.sendMessage("§7• §oУдерживайте ЛКМ, чтобы управлять игроком");
        return true;
    }

    private ItemStack createGraviGun() {
        ItemStack gun = new ItemStack(Material.CROSSBOW);
        ItemMeta meta = gun.getItemMeta();
        if (meta != null) {
            meta.setDisplayName("§b§l✦ Гравитационная пушка ✦");
            meta.getPersistentDataContainer().set(graviGunKey, PersistentDataType.BYTE, (byte) 1);
            gun.setItemMeta(meta);
        }
        return gun;
    }

    private boolean isGraviGun(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        Byte isGun = item.getItemMeta().getPersistentDataContainer().get(graviGunKey, PersistentDataType.BYTE);
        return isGun != null && isGun == 1;
    }

    @EventHandler
    public void onArmSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;

        Player shooter = event.getPlayer();
        ItemStack item = shooter.getInventory().getItemInMainHand();
        if (!isGraviGun(item)) return;

        // ПУЛЕНЕПРОБИВАЕМОЕ ЧТЕНИЕ КОНФИГА (исключает ошибку double -> int)
        int rangeInt = getConfig().getInt("capture-range", 20);
        double range = (double) rangeInt;

        // Используем современный API Paper без двусмысленности
        RayTraceResult result = shooter.rayTraceEntities(range, org.bukkit.FluidCollisionMode.NEVER, false);
        
        if (result == null || !(result.getHitEntity() instanceof Player target)) return;
        if (target.equals(shooter)) return;

        if (capturedPlayers.containsKey(target.getUniqueId())) {
            UUID currentCaptor = capturedPlayers.get(target.getUniqueId());
            if (currentCaptor.equals(shooter.getUniqueId())) {
                releasePlayer(target);
                shooter.sendMessage("§b§l[Грави-пушка] §7Игрок §e" + target.getName() + " §7освобождён.");
                return;
            }
        }

        UUID previousCaptured = getCapturedBy(shooter.getUniqueId());
        if (previousCaptured != null) {
            Player prev = Bukkit.getPlayer(previousCaptured);
            if (prev != null) releasePlayer(prev);
        }

        capturedPlayers.put(target.getUniqueId(), shooter.getUniqueId());
        fallDamageImmunity.put(target.getUniqueId(), System.currentTimeMillis() + 5000L);

        shooter.sendMessage("§b§l[Грави-пушка] §aЗахвачен игрок §e" + target.getName() + "§a!");
        shooter.playSound(shooter.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 2.0f);

        target.sendMessage("§c§l[!] §7Вас захватили с помощью гравитационной пушки!");
        target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 0.5f);
        target.getWorld().spawnParticle(Particle.PORTAL, target.getLocation().add(0.0, 1.0, 0.0), 50, 0.5, 1.0, 0.5, 0.1);
    }

    @EventHandler
    public void onItemHeld(PlayerItemHeldEvent event) {
        UUID capturedId = getCapturedBy(event.getPlayer().getUniqueId());
        if (capturedId != null) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) releasePlayer(captured);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        UUID capturedId = getCapturedBy(id);
        if (capturedId != null) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) releasePlayer(captured);
        }
        capturedPlayers.remove(id);
        fallDamageImmunity.remove(id);
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (capturedPlayers.containsKey(player.getUniqueId())) {
            Location from = event.getFrom();
            Location to = event.getTo();
            if (to != null && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (capturedPlayers.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (capturedPlayers.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            if (capturedPlayers.containsKey(player.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (event.getCause() == EntityDamageEvent.DamageCause.FALL) {
                Long immunityUntil = fallDamageImmunity.get(player.getUniqueId());
                if (immunityUntil != null && System.currentTimeMillis() < immunityUntil) {
                    event.setCancelled(true);
                    fallDamageImmunity.remove(player.getUniqueId());
                }
            }
        }
    }

    private UUID getCapturedBy(UUID adminId) {
        for (Map.Entry<UUID, UUID> entry : capturedPlayers.entrySet()) {
            if (entry.getValue().equals(adminId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private void releasePlayer(Player player) {
        capturedPlayers.remove(player.getUniqueId());
        int immunitySeconds = getConfig().getInt("fall-immunity-seconds", 3);
        long immunityMillis = (long) immunitySeconds * 1000L;
        fallDamageImmunity.put(player.getUniqueId(), System.currentTimeMillis() + immunityMillis);
        player.sendMessage("§a§l[!] §7Вас освободили.");
        player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation().add(0.0, 1.0, 0.0), 30, 0.5, 0.5, 0.5, 0.05);
    }

    private class CaptureTask extends BukkitRunnable {
        @Override
        public void run() {
            // ПУЛЕНЕПРОБИВАЕМОЕ ЧТЕНИЕ КОНФИГА
            int distInt = getConfig().getInt("hold-distance", 3);
            double holdDistance = (double) distInt;

            int heightInt = getConfig().getInt("hold-height", 1);
            double holdHeight = (double) heightInt;

            int rangeInt = getConfig().getInt("capture-range", 20);
            double range = (double) rangeInt;

            for (Map.Entry<UUID, UUID> entry : new HashMap<>(capturedPlayers).entrySet()) {
                UUID capturedId = entry.getKey();
                UUID adminId = entry.getValue();

                Player admin = Bukkit.getPlayer(adminId);
                Player captured = Bukkit.getPlayer(capturedId);

                if (admin == null || captured == null) {
                    capturedPlayers.remove(capturedId);
                    continue;
                }

                ItemStack item = admin.getInventory().getItemInMainHand();
                if (!isGraviGun(item)) {
                    releasePlayer(captured);
                    continue;
                }

                RayTraceResult result = admin.rayTraceEntities(range, org.bukkit.FluidCollisionMode.NEVER, false);
                
                if (result == null || !result.getHitEntity().equals(captured)) {
                    releasePlayer(captured);
                    continue;
                }

                Vector direction = admin.getLocation().getDirection().normalize();
                Location targetLoc = admin.getEyeLocation().add(direction.multiply(holdDistance));
                targetLoc.add(0.0, holdHeight - 1.5, 0.0);
                targetLoc.setDirection(captured.getLocation().getDirection());

                captured.teleport(targetLoc);
                captured.getWorld().spawnParticle(Particle.ENCHANT, captured.getLocation().add(0.0, 1.0, 0.0), 5, 0.2, 0.2, 0.2, 0.05);
            }
        }
    }
}
