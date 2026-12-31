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
    // Ключ: UUID захваченного игрока, Значение: UUID админа
    private final Map<UUID, UUID> capturedPlayers = new HashMap<>();
    // Иммунитет к урону от падения после освобождения
    private final Map<UUID, Long> fallDamageImmunity = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        graviGunKey = new NamespacedKey(this, "is_gravi_gun");
        getServer().getPluginManager().registerEvents(this, this);

        // Запускаем таск, который обновляет позиции захваченных игроков каждую тик
        new CaptureTask().runTaskTimer(this, 1L, 1L);

        getLogger().info("§b§l[GraviGun] §aПлагин активирован!");
    }

    @Override
    public void onDisable() {
        // Освобождаем всех захваченных игроков при выключении
        for (UUID capturedId : capturedPlayers.keySet()) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) {
                fallDamageImmunity.put(capturedId, System.currentTimeMillis() + 3000);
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
        player.sendMessage("§7• §oОтведите взгляд или уберите пушку — игрок упадёт");
        return true;
    }

    private ItemStack createGraviGun() {
        // Используем арбалет — визуально похож на пушку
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

    // ================= ЛКМ (взмах рукой) — захват/освобождение =================
    @EventHandler
    public void onArmSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;

        Player shooter = event.getPlayer();
        ItemStack item = shooter.getInventory().getItemInMainHand();
        if (!isGraviGun(item)) return;

        // Ищем игрока, на которого смотрит админ
        double range = getConfig().getDouble("capture-range", 20);
        RayTraceResult result = shooter.rayTraceEntities(range, false);
        if (result == null || !(result.getHitEntity() instanceof Player target)) return;

        // Нельзя захватить самого себя
        if (target.equals(shooter)) return;

        // Если этот игрок уже захвачен ЭТИМ же админом — освобождаем (переключатель)
        if (capturedPlayers.containsKey(target.getUniqueId())) {
            UUID currentCaptor = capturedPlayers.get(target.getUniqueId());
            if (currentCaptor.equals(shooter.getUniqueId())) {
                releasePlayer(target);
                shooter.sendMessage("§b§l[Грави-пушка] §7Игрок §e" + target.getName() + " §7освобождён.");
                return;
            }
        }

        // Если админ уже держит кого-то — освобождаем предыдущего
        UUID previousCaptured = getCapturedBy(shooter.getUniqueId());
        if (previousCaptured != null) {
            Player prev = Bukkit.getPlayer(previousCaptured);
            if (prev != null) releasePlayer(prev);
        }

        // Захватываем нового игрока
        capturedPlayers.put(target.getUniqueId(), shooter.getUniqueId());
        fallDamageImmunity.put(target.getUniqueId(), System.currentTimeMillis() + 5000);

        shooter.sendMessage("§b§l[Грави-пушка] §aЗахвачен игрок §e" + target.getName() + "§a!");
        shooter.playSound(shooter.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 2.0f);

        target.sendMessage("§c§l[!] §7Вас захватили с помощью гравитационной пушки!");
        target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 0.5f);

        // Эффект частиц при захвате
        target.getWorld().spawnParticle(Particle.PORTAL, target.getLocation().add(0, 1, 0), 50, 0.5, 1, 0.5, 0.1);
    }

    // ================= Освобождение при смене предмета в руке =================
    @EventHandler
    public void onItemHeld(PlayerItemHeldEvent event) {
        UUID capturedId = getCapturedBy(event.getPlayer().getUniqueId());
        if (capturedId != null) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) releasePlayer(captured);
        }
    }

    // ================= Освобождение при выходе из игры =================
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // Если вышел админ — освобождаем его жертву
        UUID capturedId = getCapturedBy(id);
        if (capturedId != null) {
            Player captured = Bukkit.getPlayer(capturedId);
            if (captured != null) releasePlayer(captured);
        }
        // Если вышел захваченный — удаляем из списка
        capturedPlayers.remove(id);
        fallDamageImmunity.remove(id);
    }

    // ================= Запрещаем захваченному двигаться =================
    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (capturedPlayers.containsKey(player.getUniqueId())) {
            // Разрешаем только поворот головы, но не перемещение
            Location from = event.getFrom();
            Location to = event.getTo();
            if (to != null && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
                event.setCancelled(true);
            }
        }
    }

    // ================= Запрещаем захваченному ломать/ставить блоки =================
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

    // ================= Запрещаем захваченному атаковать =================
    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            if (capturedPlayers.containsKey(player.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }

    // ================= Иммунитет к урону от падения =================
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

    // ================= Получить UUID захваченного игрока по UUID админа =================
    private UUID getCapturedBy(UUID adminId) {
        for (Map.Entry<UUID, UUID> entry : capturedPlayers.entrySet()) {
            if (entry.getValue().equals(adminId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    // ================= Освободить игрока =================
    private void releasePlayer(Player player) {
        capturedPlayers.remove(player.getUniqueId());
        fallDamageImmunity.put(player.getUniqueId(), System.currentTimeMillis() + getConfig().getLong("fall-immunity-seconds", 3) * 1000);
        player.sendMessage("§a§l[!] §7Вас освободили.");
        player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation().add(0, 1, 0), 30, 0.5, 0.5, 0.5, 0.05);
    }

    // ================= Таск, который каждую тик обновляет позицию захваченного =================
    private class CaptureTask extends BukkitRunnable {
        @Override
        public void run() {
            double holdDistance = getConfig().getDouble("hold-distance", 3);
            double holdHeight = getConfig().getDouble("hold-height", 1.5);

            // Создаём копию, чтобы можно было безопасно удалять во время итерации
            for (Map.Entry<UUID, UUID> entry : new HashMap<>(capturedPlayers).entrySet()) {
                UUID capturedId = entry.getKey();
                UUID adminId = entry.getValue();

                Player admin = Bukkit.getPlayer(adminId);
                Player captured = Bukkit.getPlayer(capturedId);

                if (admin == null || captured == null) {
                    capturedPlayers.remove(capturedId);
                    continue;
                }

                // Проверяем, что админ всё ещё держит пушку в руке
                ItemStack item = admin.getInventory().getItemInMainHand();
                if (!isGraviGun(item)) {
                    releasePlayer(captured);
                    admin.sendMessage("§b§l[Грави-пушка] §7Захват отменён (предмет убран).");
                    continue;
                }

                // Проверяем, что админ всё ещё смотрит на захваченного
                RayTraceResult result = admin.rayTraceEntities(getConfig().getDouble("capture-range", 20), false);
                if (result == null || !result.getHitEntity().equals(captured)) {
                    // Админ отвёл взгляд — освобождаем
                    releasePlayer(captured);
                    continue;
                }

                // Вычисляем точку перед админом
                Vector direction = admin.getLocation().getDirection().normalize();
                Location targetLoc = admin.getEyeLocation().add(direction.multiply(holdDistance));
                targetLoc.add(0, holdHeight - 1.5, 0); // корректируем по высоте глаз
                targetLoc.setDirection(captured.getLocation().getDirection());

                // Телепортируем захваченного игрока
                captured.teleport(targetLoc);

                // Эффект частиц между админом и захваченным (телекинез)
                captured.getWorld().spawnParticle(Particle.ENCHANT,
                        captured.getLocation().add(0, 1, 0), 5, 0.2, 0.2, 0.2, 0.05);
            }
        }
    }
}
