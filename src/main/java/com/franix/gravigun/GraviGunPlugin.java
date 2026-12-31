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
        // RayTrace используется ТОЛЬКО для
