package br.com.antilag;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class AntiLagPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<String, Deque<Long>> fluidEvents = new ConcurrentHashMap<>();
    private final Map<String, Long> protectedUntil = new ConcurrentHashMap<>();
    private final Map<String, Long> alertCooldowns = new ConcurrentHashMap<>();
    private long lastTickNanos;
    private double measuredMspt;
    private long samples;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Objects.requireNonNull(getCommand("antilag")).setExecutor(this);
        Objects.requireNonNull(getCommand("antilag")).setTabCompleter(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        lastTickNanos = System.nanoTime();
        Bukkit.getScheduler().runTaskTimer(this, this::sampleServer, 1L, 1L);
        long interval = Math.max(5, getConfig().getLong("monitor.interval-seconds", 10)) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::monitorServer, interval, interval);
        long entityInterval = Math.max(10, getConfig().getLong("entities.scan-interval-seconds", 30)) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::scanLoadedChunks, entityInterval, entityInterval);
        getLogger().info("AntiLag ativado. Modo de proteção de água: " +
                getConfig().getString("fluid-machine.mode", "ALERT_ONLY"));
    }

    @Override
    public void onDisable() {
        fluidEvents.clear();
        protectedUntil.clear();
    }

    private void sampleServer() {
        long now = System.nanoTime();
        double current = (now - lastTickNanos) / 1_000_000.0;
        lastTickNanos = now;
        if (current > 0 && current < 10_000) {
            measuredMspt = samples == 0 ? current : (measuredMspt * 0.95) + (current * 0.05);
            samples++;
        }
    }

    private boolean systemEnabled() {
        return getConfig().getBoolean("system.enabled", true);
    }

    private void monitorServer() {
        if (!systemEnabled()) return;
        double[] tps = Bukkit.getServer().getTPS();
        double tps1 = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
        double thresholdTps = getConfig().getDouble("monitor.alert-tps-below", 18.0);
        double thresholdMspt = getConfig().getDouble("monitor.alert-mspt-above", 45.0);
        if (tps1 < thresholdTps || measuredMspt > thresholdMspt) {
            String message = String.format(Locale.US,
                    "§c[AntiLag] Desempenho baixo: TPS %.2f | MSPT estimado %.2f", tps1, measuredMspt);
            alertAdmins(message, "performance");
        }
    }

    private void scanLoadedChunks() {
        if (!systemEnabled() || !getConfig().getBoolean("entities.enabled", true)) return;
        int maxItems = getConfig().getInt("entities.max-dropped-items-per-chunk", 80);
        int maxLiving = getConfig().getInt("entities.max-living-entities-per-chunk", 100);
        boolean removeItems = getConfig().getBoolean("entities.remove-excess-dropped-items", false);
        boolean protectNamed = getConfig().getBoolean("entities.protect-named-mobs", true);

        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int items = 0;
                int living = 0;
                List<Item> dropped = new ArrayList<>();
                for (Entity entity : chunk.getEntities()) {
                    if (entity instanceof Item item) {
                        items++;
                        dropped.add(item);
                    }
                    if (entity instanceof LivingEntity && !(entity instanceof Player)) living++;
                }
                if (items > maxItems || living > maxLiving) {
                    alertAdmins("§e[AntiLag] Concentração alta em " + world.getName() +
                            " chunk " + chunk.getX() + "," + chunk.getZ() +
                            " | itens: " + items + " | criaturas: " + living,
                            "entities:" + world.getUID() + ":" + chunk.getX() + ":" + chunk.getZ());
                    if (removeItems && items > maxItems) {
                        int excess = items - maxItems;
                        for (Item item : dropped) {
                            if (excess <= 0) break;
                            ItemStack stack = item.getItemStack();
                            if (protectNamed && item.getCustomName() != null) continue;
                            item.remove();
                            excess--;
                        }
                    }
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFluidFlow(BlockFromToEvent event) {
        if (!systemEnabled() || !getConfig().getBoolean("fluid-machine.enabled", true)) return;
        long now = Bukkit.getCurrentTick();
        String key = chunkKey(event.getBlock().getWorld(), event.getBlock().getChunk());
        Long until = protectedUntil.get(key);
        if (until != null && now < until &&
                "CANCEL_FLOW".equalsIgnoreCase(getConfig().getString("fluid-machine.mode", "ALERT_ONLY"))) {
            event.setCancelled(true);
            return;
        }

        long window = Math.max(5, getConfig().getLong("fluid-machine.window-ticks", 20));
        Deque<Long> times = fluidEvents.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            times.addLast(now);
            while (!times.isEmpty() && now - times.peekFirst() > window) times.removeFirst();
            int limit = getConfig().getInt("fluid-machine.max-flow-events-per-chunk", 120);
            if (times.size() == limit + 1) {
                long cooldown = Math.max(20, getConfig().getLong("fluid-machine.cooldown-ticks", 100));
                protectedUntil.put(key, now + cooldown);
                alertAdmins("§c[AntiLag] Possível máquina de fluxo repetitivo detectada em " +
                        event.getBlock().getWorld().getName() + " chunk " +
                        event.getBlock().getChunk().getX() + "," + event.getBlock().getChunk().getZ() +
                        " | " + times.size() + " atualizações em " + window + " ticks.",
                        "fluid:" + key);
                if ("CANCEL_FLOW".equalsIgnoreCase(getConfig().getString("fluid-machine.mode", "ALERT_ONLY"))) {
                    event.setCancelled(true);
                }
            }
        }
        if (protectedUntil.size() > 4096) {
            protectedUntil.entrySet().removeIf(entry -> entry.getValue() < now);
        }
    }

    private String chunkKey(World world, Chunk chunk) {
        return world.getUID() + ":" + chunk.getX() + ":" + chunk.getZ();
    }

    private void alertAdmins(String message, String alertKey) {
        long now = System.currentTimeMillis();
        long cooldown = Math.max(10, getConfig().getLong("alerts.cooldown-seconds", 60)) * 1000L;
        Long last = alertCooldowns.get(alertKey);
        if (last != null && now - last < cooldown) return;
        alertCooldowns.put(alertKey, now);
        if (alertCooldowns.size() > 4096) {
            alertCooldowns.entrySet().removeIf(entry -> now - entry.getValue() > cooldown * 2);
        }
        if (getConfig().getBoolean("alerts.console", true)) getLogger().warning(message.replaceAll("§[0-9a-fk-or]", ""));
        if (getConfig().getBoolean("alerts.chat-enabled", true) &&
                getConfig().getBoolean("alerts.admins-online", true)) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.isOp() || player.hasPermission("antilag.admin")) player.sendMessage(message);
            }
        }
    }

    private boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("antilag.admin");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!isAdmin(sender)) {
            sender.sendMessage("§cVocê não tem permissão.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            double tps = Bukkit.getServer().getTPS()[0];
            sender.sendMessage("§8§m------------------------------");
            sender.sendMessage("§6AntiLag §7- Status");
            sender.sendMessage(String.format(Locale.US, "§fTPS: §a%.2f §7| MSPT estimado: §e%.2f", Math.min(20, tps), measuredMspt));
            sender.sendMessage("§fMundos: §e" + Bukkit.getWorlds().size() + " §7| Jogadores: §e" + Bukkit.getOnlinePlayers().size());
            sender.sendMessage("§fSistema: " + (systemEnabled() ? "§aON" : "§cOFF") +
                    " §7| Mensagens no chat: " + (getConfig().getBoolean("alerts.chat-enabled", true) ? "§aON" : "§cOFF"));
            sender.sendMessage("§fProteção de água: §e" + getConfig().getString("fluid-machine.mode", "ALERT_ONLY"));
            sender.sendMessage("§7Use /antilag on|off, /antilag msg on|off, /antilag scan ou /antilag reload");
            sender.sendMessage("§8§m------------------------------");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "on", "off" -> {
                boolean enabled = args[0].equalsIgnoreCase("on");
                getConfig().set("system.enabled", enabled);
                saveConfig();
                sender.sendMessage("§6[AntiLag] §fMonitoramento: " + (enabled ? "§aATIVADO" : "§cDESATIVADO"));
            }
            case "msg" -> {
                if (args.length < 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                    sender.sendMessage("§cUse: /antilag msg on|off");
                    return true;
                }
                boolean enabled = args[1].equalsIgnoreCase("on");
                getConfig().set("alerts.chat-enabled", enabled);
                saveConfig();
                sender.sendMessage("§6[AntiLag] §fMensagens automáticas no chat: " +
                        (enabled ? "§aATIVADAS" : "§cDESATIVADAS"));
            }
            case "scan" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cUse esse comando dentro do jogo.");
                    return true;
                }
                Chunk chunk = player.getLocation().getChunk();
                int entities = chunk.getEntities().length;
                long items = Arrays.stream(chunk.getEntities()).filter(e -> e instanceof Item).count();
                sender.sendMessage("§6[AntiLag] §fChunk " + chunk.getX() + "," + chunk.getZ() +
                        " | entidades: §e" + entities + " §7| itens: §e" + items);
            }
            case "alerts" -> {
                if (args.length < 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                    sender.sendMessage("§cUse: /antilag alerts on|off");
                    return true;
                }
                getConfig().set("alerts.admins-online", args[1].equalsIgnoreCase("on"));
                saveConfig();
                sender.sendMessage("§aAlertas para staff: " + args[1]);
            }
            case "reload" -> {
                reloadConfig();
                sender.sendMessage("§aConfiguração do AntiLag recarregada.");
            }
            default -> sender.sendMessage("§cComandos: /antilag status, /antilag on|off, /antilag msg on|off, /antilag scan, /antilag alerts on|off, /antilag reload");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!isAdmin(sender)) return Collections.emptyList();
        if (args.length == 1) return List.of("status", "on", "off", "msg", "scan", "alerts", "reload");
        if (args.length == 2 && (args[0].equalsIgnoreCase("alerts") || args[0].equalsIgnoreCase("msg"))) return List.of("on", "off");
        return Collections.emptyList();
    }
}