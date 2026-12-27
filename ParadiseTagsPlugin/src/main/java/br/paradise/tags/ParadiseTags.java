package br.paradise.tags;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ParadiseTags extends JavaPlugin implements Listener {
    // a ordem define a posição no tab e o símbolo da textura (U+E001 em diante)
    private static final List<String> TAGS = List.of("dono", "dev", "natal", "membro", "gold", "redstone", "esmerald", "midia", "youtuber", "staff", "moderator");
    private static final List<String> ORDEM = List.of("dono", "dev", "moderator", "staff", "youtuber", "midia", "natal", "esmerald", "redstone", "gold", "membro");
    private static final Pattern TEMPO = Pattern.compile("(\\d{1,5})([dhm])");
    private File file;
    private YamlConfiguration data;

    private static class Menu implements InventoryHolder {
        Inventory inv;
        int page;
        final Map<Integer, String> slots = new HashMap<>();
        public Inventory getInventory() { return inv; }
    }

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        file = new File(getDataFolder(), "tags.yml");
        data = YamlConfiguration.loadConfiguration(file);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getOnlinePlayers().forEach(this::apply);
        Bukkit.getScheduler().runTaskTimer(this, this::expire, 20L, 20L);
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { getLogger().severe("Erro ao salvar tags: " + e.getMessage()); }
    }

    private void expire() {
        long now = System.currentTimeMillis();
        for (String id : new ArrayList<>(data.getKeys(false))) {
            long end = data.getLong(id + ".fim");
            if (end > 0 && end <= now) {
                remove(id);
                Player p = Bukkit.getPlayer(UUID.fromString(id));
                if (p != null) p.sendMessage(Component.text("Sua tag acabou.", NamedTextColor.YELLOW));
            }
        }
    }

    private void remove(String id) {
        data.set(id, null);
        save();
        Player p = Bukkit.getPlayer(UUID.fromString(id));
        if (p != null) apply(p);
    }

    private String tagOf(Player p) {
        String id = p.getUniqueId().toString();
        long end = data.getLong(id + ".fim");
        if (end > 0 && end <= System.currentTimeMillis()) return "membro";
        String tag = data.getString(id + ".tag", "membro");
        return TAGS.contains(tag) ? tag : "membro";
    }

    private Component prefix(String tag) {
        String glyph = String.valueOf((char) (0xE001 + TAGS.indexOf(tag)));
        return Component.text(glyph, NamedTextColor.WHITE).append(Component.text(" "));
    }

    private String teamName(Player p) {
        return "pt" + (char) ('a' + ORDEM.indexOf(tagOf(p))) + p.getName();
    }

    private void clearTeam(Player p) {
        for (Team t : Bukkit.getScoreboardManager().getMainScoreboard().getTeams())
            if (t.getName().startsWith("pt") && t.getName().length() > 3 && t.getName().substring(3).equals(p.getName())) t.unregister();
    }

    private void apply(Player p) {
        clearTeam(p);
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = board.registerNewTeam(teamName(p));
        team.prefix(prefix(tagOf(p)));
        team.addEntry(p.getName());
        p.playerListName(prefix(tagOf(p)).append(Component.text(p.getName(), NamedTextColor.WHITE)));
    }

    @EventHandler
    public void join(PlayerJoinEvent e) { apply(e.getPlayer()); }

    @EventHandler
    public void quit(PlayerQuitEvent e) { clearTeam(e.getPlayer()); }

    @EventHandler
    public void chat(AsyncChatEvent e) {
        Component pre = prefix(tagOf(e.getPlayer()));
        e.renderer((source, name, message, viewer) -> pre.append(Component.text(source.getName() + ": ", NamedTextColor.WHITE)).append(message));
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.isOp()) return msg(s, "Somente OP pode usar este comando.");
        if (cmd.getName().equals("vip")) {
            if (!(s instanceof Player p) || a.length != 1 || !a[0].equalsIgnoreCase("menu")) return msg(s, "Use no jogo: /vip menu");
            open(p, 0);
            return true;
        }
        if (a.length == 2 && a[0].equalsIgnoreCase("remover")) {
            OfflinePlayer t = find(a[1]);
            if (t == null) return msg(s, "Esse jogador nunca entrou no servidor.");
            remove(t.getUniqueId().toString());
            return msg(s, "Tag removida.");
        }
        if (a.length != 3) return msg(s, "Use: /tag <jogador> <tag> <30d|12h|10m|perm>  ou  /tag remover <jogador>");
        OfflinePlayer t = find(a[0]);
        if (t == null) return msg(s, "Esse jogador nunca entrou no servidor.");
        String tag = a[1].toLowerCase(Locale.ROOT);
        if (!TAGS.contains(tag)) return msg(s, "Tags: " + String.join(", ", TAGS));
        long dur = 0;
        String tempo = a[2].toLowerCase(Locale.ROOT);
        if (!tempo.equals("perm")) {
            Matcher m = TEMPO.matcher(tempo);
            if (!m.matches()) return msg(s, "Duração inválida. Exemplos: 30d, 12h, 10m, perm");
            long unit = m.group(2).equals("d") ? 86_400_000L : m.group(2).equals("h") ? 3_600_000L : 60_000L;
            dur = Long.parseLong(m.group(1)) * unit;
            if (dur == 0) return msg(s, "A duração precisa ser maior que zero.");
        }
        String id = t.getUniqueId().toString();
        data.set(id + ".nome", t.getName());
        data.set(id + ".tag", tag);
        data.set(id + ".duracao", tempo);
        data.set(id + ".fim", dur == 0 ? 0L : System.currentTimeMillis() + dur);
        save();
        if (t.getPlayer() != null) apply(t.getPlayer());
        return msg(s, "Tag " + tag + " dada a " + t.getName() + " (" + tempo + ").");
    }

    private OfflinePlayer find(String name) {
        Player p = Bukkit.getPlayerExact(name);
        return p != null ? p : Bukkit.getOfflinePlayerIfCached(name);
    }

    private boolean msg(CommandSender s, String text) {
        s.sendMessage(Component.text(text, NamedTextColor.YELLOW));
        return true;
    }

    private Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private String left(long end) {
        if (end == 0) return "permanente";
        long min = Math.max(0, end - System.currentTimeMillis()) / 60_000;
        return (min / 1440) + "d " + (min / 60 % 24) + "h " + (min % 60) + "m";
    }

    private void open(Player admin, int page) {
        List<String> ids = new ArrayList<>(data.getKeys(false));
        Menu menu = new Menu();
        menu.page = Math.max(0, Math.min(page, Math.max(0, ids.size() - 1) / 45));
        menu.inv = Bukkit.createInventory(menu, 54, Component.text("Tags ativas"));
        for (int i = 0; i < 45 && menu.page * 45 + i < ids.size(); i++) {
            String id = ids.get(menu.page * 45 + i);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(UUID.fromString(id)));
            meta.displayName(line(data.getString(id + ".nome", "?"), NamedTextColor.WHITE));
            meta.lore(List.of(
                    line("Tag: " + data.getString(id + ".tag"), NamedTextColor.AQUA),
                    line("Duração: " + data.getString(id + ".duracao"), NamedTextColor.GRAY),
                    line("Falta: " + left(data.getLong(id + ".fim")), NamedTextColor.GREEN),
                    line("Clique direito para remover a tag", NamedTextColor.RED)));
            head.setItemMeta(meta);
            menu.inv.setItem(i, head);
            menu.slots.put(i, id);
        }
        menu.inv.setItem(45, arrow("Página anterior"));
        menu.inv.setItem(53, arrow("Próxima página"));
        admin.openInventory(menu.inv);
    }

    private ItemStack arrow(String name) {
        ItemStack item = new ItemStack(Material.ARROW);
        var meta = item.getItemMeta();
        meta.displayName(line(name, NamedTextColor.WHITE));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.isOp()) return;
        int slot = e.getRawSlot();
        String id = menu.slots.get(slot);
        int page = menu.page;
        if (id != null && e.isRightClick()) remove(id);
        else if (slot == 45) page--;
        else if (slot == 53) page++;
        else return;
        int next = page;
        Bukkit.getScheduler().runTask(this, () -> open(p, next));
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}