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
        player.sendMessage("§7• Наведитесь на игрока и нажмите §eЛКМ §7или §eПКМ §7для захвата");
        player.sendMessage("§7• §oУдерживайте пушку в руке, чтобы управлять игроком");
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

    // ================= ЛКМ (взмах рукой) =================
    @EventHandler
    public void onArmSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;

        Player shooter = event.getPlayer();
        ItemStack item = shooter.getInventory().getItemInMainHand();
        if (!isGraviGun(item)) return;

        int range = getConfig().getInt("capture-range", 20);
        // RayTrace используется ТОЛЬКО для первичного захвата
        org.bukkit.util.RayTraceResult result = shooter.rayTraceEntities(range, false);
        
        if (result != null && result.getHitEntity() instanceof Player target) {
            attemptCapture(shooter, target);
        }
    }

    // ================= ПКМ (прямой клик по игроку) =================
    @EventHandler
    public void onPlayerInteract(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Player target)) return;
        
        Player shooter = event.getPlayer();
        ItemStack item = shooter.getInventory().getItemInMainHand();
        if (!isGraviGun(item)) return;

        event.setCancelled(true); // Отменяем открытие инвентаря/торговли
        attemptCapture(shooter, target);
    }

    // ================= ОБЩАЯ ЛОГИКА ЗАХВАТА =================
    private void attemptCapture(Player shooter, Player target) {
        if (target.equals(shooter)) return;

        // Если игрок уже захвачен этим же админом — освобождаем его (переключатель)
        if (capturedPlayers.containsKey(target.getUniqueId())) {
            UUID currentCaptor = capturedPlayers.get(target.getUniqueId());
            if (currentCaptor.equals(shooter.getUniqueId())) {
                releasePlayer(target);
                shooter.sendMessage("§b§l[Грави-пушка] §7Игрок §e" + target.getName() + " §7освобождён.");
                return;
            }
        }

        // Если админ уже держит кого-то другого — освобождаем предыдущего
        UUID previousCaptured = getCapturedBy(shooter.getUniqueId());
        if (previousCaptured != null) {
            Player prev = Bukkit.getPlayer(previousCaptured);
            if (prev != null) releasePlayer(prev);
        }

        // Захватываем нового игрока
        capturedPlayers.put(target.getUniqueId(), shooter.getUniqueId());
        fallDamageImmunity.put(target.getUniqueId(), System.currentTimeMillis() + 5000L);

        shooter.sendMessage("§b§l[Грави-пушка] §aЗахвачен игрок §e" + target.getName() + "§a!");
        shooter.playSound(shooter.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 2.0f);

        target.sendMessage("§c§l[!] §7Вас захватили с помощью гравитационной пушки!");
        target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 0.5f);
        target.getWorld().spawnParticle(Particle.PORTAL, target.getLocation().add(0.0, 1.0, 0.0), 50, 0.5, 1.0, 0.5, 0.1);
    }

    // ================= ОСВОБОЖДЕНИЕ ПРИ СМЕНЕ ПРЕДМЕТА =================
    @EventHandler
    public void onItemHeld(PlayerItemHeldEvent event) {
        UUID capturedId = getCapturedBy(event.getPlayer().getUniqueId());
        if (capturedId != null) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) releasePlayer(captured);
        }
    }

    // ================= ОСВОБОЖДЕНИЕ ПРИ ВЫХОДЕ ИЗ ИГРЫ =================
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

    // ================= ЗАПРЕТ ДЕЙСТВИЙ ЗАХВАЧЕННОМУ =================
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

    // ================= ИММУНИТЕТ К УРОНУ ОТ ПАДЕНИЯ =================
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

    // ================= ЗАДАЧА ОБНОВЛЕНИЯ ПОЗИЦИИ (ИСПРАВЛЕНА) =================
    private class CaptureTask extends BukkitRunnable {
        @Override
        public void run() {
            int distInt = getConfig().getInt("hold-distance", 3);
            double holdDistance = (double) distInt;

            int heightInt = getConfig().getInt("hold-height", 1);
            double holdHeight = (double) heightInt;

            int range = getConfig().getInt("capture-range", 20);
            // Добавляем небольшой буфер к дальности, чтобы захват не слетал при малейшем движении
            double maxAllowedDistance = range + 5.0; 

            for (Map.Entry<UUID, UUID> entry : new HashMap<>(capturedPlayers).entrySet()) {
                UUID capturedId = entry.getKey();
                UUID adminId = entry.getValue();

                Player admin = Bukkit.getPlayer(adminId);
                Player captured = Bukkit.getPlayer(capturedId);

                // Если кто-то вышел с сервера — освобождаем
                if (admin == null || captured == null) {
                    capturedPlayers.remove(capturedId);
                    continue;
                }

                // Если админ убрал пушку из руки — освобождаем
                ItemStack item = admin.getInventory().getItemInMainHand();
                if (!isGraviGun(item)) {
                    releasePlayer(captured);
                    continue;
                }

                // ИСПРАВЛЕНИЕ: Проверяем дистанцию вместо строгого rayTrace.
                // Это позволяет игроку ударяться о блоки или чуть сдвигаться, не разрывая захват.
                if (admin.getLocation().distance(captured.getLocation()) > maxAllowedDistance) {
                    releasePlayer(captured);
                    admin.sendMessage("§b§l[Грави-пушка] §7Слишком большое расстояние, захват разорван.");
                    continue;
                }

                // Вычисляем позицию перед админом
                Vector direction = admin.getLocation().getDirection().normalize();
                Location targetLoc = admin.getEyeLocation().add(direction.multiply(holdDistance));
                targetLoc.add(0.0, holdHeight - 1.5, 0.0);
                targetLoc.setDirection(captured.getLocation().getDirection());

                // Телепортируем захваченного игрока
                captured.teleport(targetLoc);
                
                // Визуальный эффект телекинеза
                captured.getWorld().spawnParticle(Particle.ENCHANT, captured.getLocation().add(0.0, 1.0, 0.0), 5, 0.2, 0.2, 0.2, 0.05);
            }
        }
    }
}
