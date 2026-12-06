package br.com.enderplus;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class EnderPlusPlugin extends JavaPlugin implements Listener {
    private final Map<UUID, Inventory> openInventories = new HashMap<>();
    private File dataFolder;

    @Override
    public void onEnable() {
        dataFolder = new File(getDataFolder(), "players");
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            getLogger().severe("Não foi possível criar a pasta de dados dos jogadores.");
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("EnderPlus ativado: 54 slots para todos os jogadores.");
    }

    @Override
    public void onDisable() {
        for (Map.Entry<UUID, Inventory> entry : openInventories.entrySet()) {
            saveInventory(entry.getKey(), entry.getValue());
        }
        openInventories.clear();
    }

    private Inventory createInventory(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, ChatColor.DARK_PURPLE + "Ender Chest");
        YamlConfiguration data = loadData(player.getUniqueId());
        for (int slot = 0; slot < 54; slot++) {
            Object value = data.get("items." + slot);
            if (value instanceof ItemStack item && item.getType() != Material.AIR) {
                inventory.setItem(slot, item);
            }
        }
        openInventories.put(player.getUniqueId(), inventory);
        return inventory;
    }

    private YamlConfiguration loadData(UUID uuid) {
        File file = new File(dataFolder, uuid + ".yml");
        return YamlConfiguration.loadConfiguration(file);
    }

    private void saveInventory(UUID uuid, Inventory inventory) {
        YamlConfiguration data = new YamlConfiguration();
        for (int slot = 0; slot < 54; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && item.getType() != Material.AIR) {
                data.set("items." + slot, item);
            }
        }
        try {
            data.save(new File(dataFolder, uuid + ".yml"));
        } catch (IOException exception) {
            getLogger().severe("Falha ao salvar o Ender Chest de " + uuid + ": " + exception.getMessage());
        }
    }

    private void openEnderChest(Player player) {
        // Se já houver um Ender Chest expandido aberto, feche-o primeiro
        // para salvar seu conteúdo antes de carregar a nova tela.
        if (openInventories.containsKey(player.getUniqueId())) {
            player.closeInventory();
        }
        Inventory inventory = createInventory(player);
        player.openInventory(inventory);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Este comando só pode ser usado por um jogador.");
            return true;
        }
        if (!player.hasPermission("enderplus.use")) {
            player.sendMessage(ChatColor.RED + "Você não tem permissão para usar este comando.");
            return true;
        }
        openEnderChest(player);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEnderChestClick(PlayerInteractEvent event) {
        if (event.getHand() == null || event.getHand().name().equals("OFF_HAND")) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null || event.getClickedBlock().getType() != Material.ENDER_CHEST) return;
        event.setCancelled(true);
        openEnderChest(event.getPlayer());
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Inventory tracked = openInventories.get(player.getUniqueId());
        if (tracked == null || tracked != event.getInventory()) return;
        saveInventory(player.getUniqueId(), tracked);
        openInventories.remove(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Inventory inventory = openInventories.remove(uuid);
        if (inventory != null) saveInventory(uuid, inventory);
    }
}