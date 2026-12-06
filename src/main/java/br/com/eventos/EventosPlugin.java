package br.com.eventos;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class EventosPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<UUID, Snapshot> participants = new HashMap<>();
    private final Set<UUID> eliminated = new HashSet<>();
    private final Set<UUID> spectators = new HashSet<>();
    private final Map<String, ItemStack[]> kits = new HashMap<>();
    private File dataFile;
    private YamlConfiguration data;
    private Location arena;
    private String mode;
    private boolean active, open, pvp;

    @Override public void onEnable() {
        saveDefaultConfig();
        loadArena();
        loadKits();
        dataFile = new File(getDataFolder(), "participants.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        if (getCommand("evento") != null) {
            getCommand("evento").setExecutor(this);
            getCommand("evento").setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this, this);
        for (String key : data.getKeys(false)) {
            try { participants.put(UUID.fromString(key), Snapshot.from(data.getConfigurationSection(key))); }
            catch (Exception ex) { getLogger().warning("Não foi possível carregar o backup " + key); }
        }
        getLogger().info("Eventos habilitado.");
    }

    @Override public void onDisable() {
        saveAll();
        for (UUID id : new HashSet<>(participants.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restore(p);
        }
    }

    private void loadArena() {
        String world = getConfig().getString("arena.world", "");
        World w = Bukkit.getWorld(world);
        if (w != null) arena = new Location(w, getConfig().getDouble("arena.x"), getConfig().getDouble("arena.y"),
                getConfig().getDouble("arena.z"), (float)getConfig().getDouble("arena.yaw"), (float)getConfig().getDouble("arena.pitch"));
        pvp = getConfig().getBoolean("pvp-default", true);
    }
    private void loadKits() {
        for (String m : List.of("uhc","sword","sumo","mace","crystal")) {
            if (getConfig().isList("kits." + m)) {
                List<?> list = getConfig().getList("kits." + m);
                if (list != null) kits.put(m, list.toArray(new ItemStack[0]));
            }
        }
    }
    private void saveAll() {
        for (var e : participants.entrySet()) data.set(e.getKey().toString(), e.getValue().toSection());
        try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Falha ao salvar backups: " + e.getMessage()); }
    }
    private void saveSnapshot(UUID id, Snapshot s) {
        participants.put(id, s); data.set(id.toString(), s.toSection());
        try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Falha ao salvar backup: " + e.getMessage()); }
    }
    private void loadSnapshot(Player p) {
        var sec = data.getConfigurationSection(p.getUniqueId().toString());
        if (sec != null) participants.put(p.getUniqueId(), Snapshot.from(sec));
    }
    private void restore(Player p) {
        Snapshot s = participants.remove(p.getUniqueId());
        if (s == null) { loadSnapshot(p); s = participants.remove(p.getUniqueId()); }
        if (s == null) return;
        p.teleport(s.location);
        p.getInventory().setContents(s.contents);
        p.getInventory().setArmorContents(s.armor);
        p.getInventory().setExtraContents(s.extra);
        p.setGameMode(s.gameMode);
        p.setHealth(Math.max(1.0, Math.min(s.health, p.getMaxHealth())));
        p.setFoodLevel(s.food);
        p.setSaturation((float)s.saturation);
        p.setLevel(s.level);
        p.setExp(s.exp);
        p.setAllowFlight(s.allowFlight);
        p.setFlying(s.allowFlight && s.flying);
        p.setFireTicks(s.fireTicks);
        p.getActivePotionEffects().forEach(effect -> p.removePotionEffect(effect.getType()));
        s.effects.forEach(p::addPotionEffect);
        eliminated.remove(p.getUniqueId()); spectators.remove(p.getUniqueId());
        data.set(p.getUniqueId().toString(), null);
        try { data.save(dataFile); } catch (IOException ignored) {}
    }
    private boolean admin(Player p) { return p.isOp(); }
    private boolean nearArena(Player p) {
        return arena != null && p.getWorld().equals(arena.getWorld())
                && p.getLocation().distanceSquared(arena) <= Math.pow(getConfig().getDouble("admin-radius",80),2);
    }
    private boolean participant(Player p) { return participants.containsKey(p.getUniqueId()); }
    private void msg(CommandSender s, String t) { s.sendMessage(ChatColor.GOLD + "[Eventos] " + ChatColor.YELLOW + t); }
    private void start(Player admin, String m) {
        if (active) { msg(admin, "Já existe um evento ativo."); return; }
        if (arena == null) { msg(admin, "Defina a arena com /evento setarena."); return; }
        if (!kits.containsKey(m)) { msg(admin, "Kit não configurado. Prepare o inventário e use /evento kit salvar " + m + "."); return; }
        mode=m; active=true; open=true; eliminated.clear(); spectators.clear();
        for (Player p : Bukkit.getOnlinePlayers()) if (participant(p)) { p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setExtraContents(null); }
        Bukkit.broadcastMessage(ChatColor.GOLD + "[Eventos] Inscrições abertas para " + m.toUpperCase() + "! Use /evento entrar.");
    }
    private void join(Player p) {
        if (!active || !open) { msg(p,"Não há inscrições abertas."); return; }
        if (participant(p)) { msg(p,"Você já está no evento."); return; }
        Snapshot s = new Snapshot(p);
        saveSnapshot(p.getUniqueId(), s);
        p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setExtraContents(null);
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(arena);
        ItemStack[] kit = kits.get(mode);
        if (kit != null) p.getInventory().setContents(kit.clone());
        eliminated.remove(p.getUniqueId()); spectators.remove(p.getUniqueId());
        msg(p,"Você entrou no evento " + mode.toUpperCase() + ".");
    }
    private void leave(Player p) {
        if (!participant(p)) { msg(p,"Você não está em um evento."); return; }
        restore(p); msg(p,"Você saiu do evento e seus itens/local originais foram restaurados.");
    }
    private void finish(Player admin) {
        if (!active) { msg(admin,"Não há evento ativo."); return; }
        for (UUID id : new HashSet<>(participants.keySet())) {
            Player p=Bukkit.getPlayer(id);
            if (p!=null) restore(p);
        }
        active=false; open=false; mode=null; eliminated.clear(); spectators.clear();
        Bukkit.broadcastMessage(ChatColor.GOLD + "[Eventos] Evento encerrado.");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if (a.length==0) { help(sender); return true; }
        String sub=a[0].toLowerCase(Locale.ROOT);
        if (sender instanceof Player p && participant(p) && !(sub.equals("sair") || sub.equals("espectar"))) {
            msg(p,"Durante o evento, só é permitido /evento sair e /evento espectar."); return true;
        }
        if (sub.equals("entrar") && sender instanceof Player p) { join(p); return true; }
        if (sub.equals("sair") && sender instanceof Player p) { leave(p); return true; }
        if (sub.equals("espectar") && sender instanceof Player p) {
            if (!participant(p) || !active) { msg(p,"Você não está em um evento."); return true; }
            spectators.add(p.getUniqueId()); p.setGameMode(GameMode.SPECTATOR); msg(p,"Modo espectador ativado."); return true;
        }
        if (!(sender instanceof Player p) || !admin(p)) { msg(sender,"Comando exclusivo para OP."); return true; }
        if (!sub.equals("setarena") && !nearArena(p)) { msg(p,"Use este comando dentro da área da arena."); return true; }
        switch (sub) {
            case "iniciar" -> { if (a.length<2) msg(p,"Use /evento iniciar <uhc|sword|sumo|mace|crystal>"); else if (List.of("uhc","sword","sumo","mace","crystal").contains(a[1].toLowerCase())) start(p,a[1].toLowerCase()); else msg(p,"Modo inválido."); }
            case "fechar" -> { open=false; msg(p,"Inscrições fechadas."); }
            case "abrir" -> { if(active){open=true;msg(p,"Inscrições abertas.");} else msg(p,"Não há evento ativo."); }
            case "terminar" -> finish(p);
            case "setarena" -> { arena=p.getLocation(); getConfig().set("arena.world",arena.getWorld().getName()); getConfig().set("arena.x",arena.getX()); getConfig().set("arena.y",arena.getY()); getConfig().set("arena.z",arena.getZ()); getConfig().set("arena.yaw",arena.getYaw()); getConfig().set("arena.pitch",arena.getPitch()); saveConfig(); msg(p,"Arena definida nesta localização."); }
            case "pvp" -> { if(a.length<2 || !(a[1].equalsIgnoreCase("on")||a[1].equalsIgnoreCase("off"))) msg(p,"Use /evento pvp on|off"); else {pvp=a[1].equalsIgnoreCase("on");msg(p,"PvP do evento: "+(pvp?"ligado":"desligado")+".");} }
            case "clear" -> { for(UUID id:participants.keySet()){Player target=Bukkit.getPlayer(id);if(target!=null){target.getInventory().clear();target.getInventory().setArmorContents(null);target.getInventory().setExtraContents(null);}} msg(p,"Inventários do evento limpos."); }
            case "kit" -> {
                if(a.length<3){msg(p,"Use /evento kit salvar|ver <modo>");break;}
                String m=a[2].toLowerCase();
                if(!List.of("uhc","sword","sumo","mace","crystal").contains(m)){msg(p,"Modo inválido.");break;}
                if(a[1].equalsIgnoreCase("salvar")){kits.put(m,p.getInventory().getContents().clone());getConfig().set("kits."+m,kits.get(m));saveConfig();msg(p,"Kit "+m+" salvo.");}
                else if(a[1].equalsIgnoreCase("ver")) msg(p,kits.containsKey(m)?"Kit "+m+" configurado.":"Kit "+m+" não configurado.");
                else msg(p,"Use salvar ou ver.");
            }
            default -> help(sender);
        }
        return true;
    }
    private void help(CommandSender s) {
        msg(s,"/evento entrar | sair | espectar");
        if(s.isOp()) msg(s,"/evento iniciar <uhc|sword|sumo|mace|crystal>, fechar, abrir, terminar, setarena, pvp on|off, clear, kit salvar|ver <modo>");
    }
    @Override public List<String> onTabComplete(CommandSender s, Command c, String a, String[] args) {
        if(args.length==1)return List.of("entrar","sair","espectar","iniciar","fechar","abrir","terminar","setarena","pvp","clear","kit").stream().filter(x->x.startsWith(args[0].toLowerCase())).toList();
        if(args.length==2 && args[0].equalsIgnoreCase("iniciar"))return List.of("uhc","sword","sumo","mace","crystal");
        if(args.length==2 && args[0].equalsIgnoreCase("kit"))return List.of("salvar","ver");
        if(args.length==3 && args[0].equalsIgnoreCase("kit"))return List.of("uhc","sword","sumo","mace","crystal");
        if(args.length==2 && args[0].equalsIgnoreCase("pvp"))return List.of("on","off");
        return List.of();
    }
    @EventHandler public void onCommandPreprocess(PlayerCommandPreprocessEvent e) {
        if(!participant(e.getPlayer()))return;
        String cmd=e.getMessage().toLowerCase(Locale.ROOT).split(" ")[0];
        if(!cmd.equals("/evento")&&!cmd.equals("/ev")){e.setCancelled(true);msg(e.getPlayer(),"Comandos bloqueados durante o evento.");}
        else {
            String[] bits=e.getMessage().toLowerCase(Locale.ROOT).split(" ");
            if(bits.length<2 || !(bits[1].equals("sair")||bits[1].equals("espectar"))) {e.setCancelled(true);msg(e.getPlayer(),"Use apenas /evento sair ou /evento espectar.");}
        }
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if(!(e.getEntity() instanceof Player victim) || !(e.getDamager() instanceof Player attacker))return;
        if(participant(victim)&&participant(attacker)){
            if(!pvp || eliminated.contains(victim.getUniqueId()) || eliminated.contains(attacker.getUniqueId()))e.setCancelled(true);
            else if("sumo".equals(mode))e.setDamage(0);
        }
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p=e.getEntity();
        if(!participant(p))return;
        e.getDrops().clear();e.setDroppedExp(0);e.setKeepInventory(true);e.setKeepLevel(true);
        eliminated.add(p.getUniqueId());
    }
    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        if(eliminated.contains(e.getPlayer().getUniqueId())) Bukkit.getScheduler().runTask(this,()->{
            Player p=e.getPlayer(); if(participant(p)){p.getInventory().clear();p.getInventory().setArmorContents(null);p.getInventory().setExtraContents(null);p.setGameMode(GameMode.SPECTATOR);spectators.add(p.getUniqueId());}
        });
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if(participant(e.getPlayer())) saveSnapshot(e.getPlayer().getUniqueId(),participants.get(e.getPlayer().getUniqueId())); }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        if(data.getConfigurationSection(p.getUniqueId().toString())!=null) Bukkit.getScheduler().runTaskLater(this,()->restore(p),1L);
    }

    private static final class Snapshot {
        Location location; ItemStack[] contents, armor, extra; GameMode gameMode;
        double health,saturation; int food,level,fireTicks; float exp; boolean allowFlight,flying;
        Collection<org.bukkit.potion.PotionEffect> effects;
        Snapshot(Player p) {
            location=p.getLocation().clone(); contents=p.getInventory().getStorageContents().clone();
            armor=p.getInventory().getArmorContents().clone(); extra=p.getInventory().getExtraContents().clone();
            gameMode=p.getGameMode();health=p.getHealth();food=p.getFoodLevel();saturation=p.getSaturation();
            level=p.getLevel();exp=p.getExp();allowFlight=p.getAllowFlight();flying=p.isFlying();
            fireTicks=p.getFireTicks();effects=new ArrayList<>(p.getActivePotionEffects());
        }
        private Snapshot() {}
        Map<String,Object> toSection() {
            Map<String,Object> m=new HashMap<>();m.put("location",location);m.put("contents",contents);m.put("armor",armor);m.put("extra",extra);
            m.put("gameMode",gameMode.name());m.put("health",health);m.put("food",food);m.put("saturation",saturation);
            m.put("level",level);m.put("exp",exp);m.put("allowFlight",allowFlight);m.put("flying",flying);m.put("fireTicks",fireTicks);m.put("effects",effects);return m;
        }
        static Snapshot from(org.bukkit.configuration.ConfigurationSection s) {
            Snapshot x=new Snapshot();x.location=(Location)s.get("location");x.contents=(ItemStack[])s.get("contents");x.armor=(ItemStack[])s.get("armor");x.extra=(ItemStack[])s.get("extra");
            x.gameMode=GameMode.valueOf(s.getString("gameMode","SURVIVAL"));x.health=s.getDouble("health",20);x.food=s.getInt("food",20);x.saturation=(float)s.getDouble("saturation",5);
            x.level=s.getInt("level");x.exp=(float)s.getDouble("exp");x.allowFlight=s.getBoolean("allowFlight");x.flying=s.getBoolean("flying");x.fireTicks=s.getInt("fireTicks");
            x.effects=(Collection<org.bukkit.potion.PotionEffect>)s.getList("effects",new ArrayList<>());return x;
        }
    }
}