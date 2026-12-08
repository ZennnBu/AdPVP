package com.aimvortex.adpvp;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class AdPVP extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final String PREFIX = "§6§lAdPVP §8» §r";
    private static final String MODE_TITLE = "§0§lAdPVP §8» §6Modes";
    private static final String ADMIN_TITLE = "§0§lAdPVP §8» §6Control";
    private static final String KIT_PREFIX = "§0§lKit Editor §8» §6";
    private static final String DEFAULT_KIT_PREFIX = "§0§lDefault Kit §8» §6";
    private static final String KIT_MODE_TITLE = "§0§lAdPVP §8» §6Default Kits";
    private static final String ADV_ADMIN_TITLE = "§0§lAdPVP §8» §6Advanced Control";
    private static final String ARENA_ADMIN_TITLE = "§0§lAdPVP §8» §6Arena Manager";
    private static final String SELECTOR_NAME = "§6§lAdPVP §8| §fModes";
    private final List<String> modeIds = List.of("axe","sword","crystal","uhc","boxing","mace","spear");
    private final Map<UUID,String> active = new HashMap<>();
    private final Map<String,Deque<UUID>> queues = new HashMap<>();
    private final Map<UUID,Match> matches = new HashMap<>();
    private final Map<UUID,Challenge> challenges = new HashMap<>();
    private final Map<UUID,UUID> spectators = new HashMap<>();
    private final Map<UUID,UUID> lastHit = new HashMap<>();
    private final Set<UUID> restoring = new HashSet<>();
    private AdvancedSystems advancedSystems;
    private YamlConfiguration players;
    private File playersFile;
    private boolean openWorldPvp = true;
    private String eventMode = null;
    private final LinkedHashSet<UUID> eventPlayers = new LinkedHashSet<>();

    private static final class Match {
        final UUID a, b;
        final List<UUID> teamA,teamB;
        final Set<UUID> eliminated=new HashSet<>();
        final String mode;
        final boolean eventMatch;
        int hitsA, hitsB;
        int winsA, winsB;
        final int bestOf;
        final String arena;
        Match(UUID a, UUID b, String mode) { this(a,b,mode,false,1,null); }
        Match(UUID a, UUID b, String mode, boolean eventMatch) { this(a,b,mode,eventMatch,1,null); }
        Match(UUID a, UUID b, String mode, boolean eventMatch, int bestOf) { this(a,b,mode,eventMatch,bestOf,null); }
        Match(UUID a, UUID b, String mode, boolean eventMatch, int bestOf, String arena) { this(a,b,mode,eventMatch,bestOf,arena,List.of(a),List.of(b)); }
        Match(UUID a, UUID b, String mode, boolean eventMatch, int bestOf, String arena,List<UUID> teamA,List<UUID> teamB) { this.a=a;this.b=b;this.mode=mode;this.eventMatch=eventMatch;this.bestOf=bestOf;this.arena=arena;this.teamA=new ArrayList<>(teamA);this.teamB=new ArrayList<>(teamB); }
        UUID opponent(UUID id) { return teamA.contains(id)?teamB.get(0):teamA.get(0); }
        boolean contains(UUID id) { return teamA.contains(id)||teamB.contains(id); }
        boolean isTeam() { return teamA.size()>1||teamB.size()>1; }
        List<UUID> all() { List<UUID> ids=new ArrayList<>(teamA);ids.addAll(teamB);return ids; }
        boolean sameTeam(UUID x,UUID y) { return teamA.contains(x)&&teamA.contains(y)||teamB.contains(x)&&teamB.contains(y); }
    }
    private record Challenge(UUID from, String mode, long created, int bestOf, String arena) {}

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResource("modes.yml", false);
        saveResource("messages.yml", false);
        playersFile = new File(getDataFolder(), "players.yml");
        players = YamlConfiguration.loadConfiguration(playersFile);
        openWorldPvp = getConfig().getBoolean("settings.open-world-pvp", true);
        Objects.requireNonNull(getCommand("adpvp")).setExecutor(this);
        Objects.requireNonNull(getCommand("adpvp")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("advocate")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        advancedSystems = new AdvancedSystems(this);
        getServer().getPluginManager().registerEvents(advancedSystems, this);
        for (String key : players.getKeys(false)) {
            try {
                UUID id=UUID.fromString(key);
                String mode=players.getString(key+".active");
                if (mode!=null && modeIds.contains(mode)) active.put(id,mode);
            } catch (IllegalArgumentException ignored) {}
        }
        getLogger().info("AdPVP ready: queues, duels, ranked stats and seven practice modes loaded.");
    }

    @Override public void onDisable() {
        if (advancedSystems != null) advancedSystems.shutdown();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (active.containsKey(p.getUniqueId())) restore(p, true);
        }
        savePlayers();
    }

    private String c(String value) { return ChatColor.translateAlternateColorCodes('&', value==null?"":value); }
    private void tell(CommandSender s,String text) { s.sendMessage(PREFIX+c(text)); }
    private boolean admin(CommandSender s) {
        if (s.hasPermission("adpvp.admin")) return true;
        tell(s,"&cYou do not have permission."); return false;
    }
    private boolean player(CommandSender s) {
        if (s instanceof Player) return true;
        tell(s,"&cThis command can only be used in-game."); return false;
    }
    private String modePath(String mode) { return "modes."+mode; }
    private String modeName(String mode) {
        YamlConfiguration m=YamlConfiguration.loadConfiguration(new File(getDataFolder(),"modes.yml"));
        return c(m.getString(modePath(mode)+".display","&6"+mode));
    }
    private Location arenaLocation(String arena,String point) {
        if(arena==null||arena.isBlank())return null;
        return location("arenas."+arena.toLowerCase(Locale.ROOT)+"."+point);
    }
    private Location matchLocation(Match m,String point) {
        Location custom=arenaLocation(m.arena,point);
        return custom!=null?custom:location(modePath(m.mode)+"."+point);
    }
    private Location location(String path) {
        String raw=getConfig().getString(path);
        if(raw==null||raw.isBlank()||raw.equalsIgnoreCase("null"))return null;
        String[] p=raw.split(",");
        if(p.length<6)return null;
        World w=Bukkit.getWorld(p[0]); if(w==null)return null;
        try { return new Location(w,Double.parseDouble(p[1]),Double.parseDouble(p[2]),Double.parseDouble(p[3]),Float.parseFloat(p[4]),Float.parseFloat(p[5])); }
        catch(NumberFormatException ex){return null;}
    }
    private void setLocation(String path,Location l) {
        getConfig().set(path,l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ()+","+l.getYaw()+","+l.getPitch());
        saveConfig();
    }
    private void savePlayers() {
        try { players.save(playersFile); }
        catch(IOException ex){getLogger().severe("Could not save players.yml: "+ex.getMessage());}
    }
    private ItemStack item(Material material,String name,String... lore) {
        ItemStack stack=new ItemStack(material);
        ItemMeta meta=stack.getItemMeta();
        meta.setDisplayName(c(name));
        if(lore.length>0) meta.setLore(Arrays.stream(lore).map(this::c).toList());
        stack.setItemMeta(meta); return stack;
    }
    private void fill(Inventory inv) {
        Material m=Material.matchMaterial(getConfig().getString("gui.filler","BLACK_STAINED_GLASS_PANE"));
        if(m==null)m=Material.BLACK_STAINED_GLASS_PANE;
        ItemStack pane=item(m," ");
        for(int i=0;i<inv.getSize();i++)inv.setItem(i,pane);
    }
    private void openModes(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,MODE_TITLE); fill(inv);
        int[] slots={10,11,12,13,14,15,16};
        Material[] fallback={Material.IRON_AXE,Material.IRON_SWORD,Material.END_CRYSTAL,Material.GOLDEN_APPLE,Material.LEATHER_CHESTPLATE,Material.MACE,Material.TRIDENT};
        for(int i=0;i<modeIds.size();i++) {
            String id=modeIds.get(i);
            Material mat=Material.matchMaterial(modeConfig(id,"icon",fallback[i].name()));
            if(mat==null)mat=fallback[i];
            inv.setItem(slots[i],item(mat,modeConfig(id,"display","&6"+id),modeConfig(id,"description","&7Practice mode"),"&8Click to join matchmaking"));
        }
        inv.setItem(22,item(Material.BOOK,"&f&lYour Kit","&7Edit your personal kit for the current mode"));
        inv.setItem(26,item(Material.GOLD_INGOT,"&6&lStatistics","&7Click to view your ranked stats"));
        p.openInventory(inv);
    }
    private String modeConfig(String id,String key,String def) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(),"modes.yml")).getString(modePath(id)+"."+key,def);
    }
    private void openAdvancedAdmin(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,ADV_ADMIN_TITLE);fill(inv);
        inv.setItem(10,item(Material.GOLD_INGOT,"&6Seasonal ELO: "+(getConfig().getBoolean("settings.seasonal-elo",true)?"&aON":"&cOFF"),"&7Toggle seasonal ranked points"));
        inv.setItem(12,item(Material.CLOCK,"&6Daily Missions: "+(getConfig().getBoolean("settings.daily-missions",true)?"&aON":"&cOFF"),"&7Toggle daily mission rewards"));
        inv.setItem(14,item(Material.EMERALD,"&6Reward Points","&7Mission points: 50 kills / 30 playtime"));
        inv.setItem(16,item(Material.BOOK,"&fAdvanced Data","&7Stored in plugins/AdPVP/advanced.yml"));
        inv.setItem(22,item(Material.ARROW,"&fBack"));p.openInventory(inv);
    }
    private void openArenaAdmin(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,ARENA_ADMIN_TITLE);fill(inv);
        inv.setItem(10,item(Material.ENDER_EYE,"&6Create / Update Arena","&7/adpvp arena set <name> <1|2>"));
        inv.setItem(13,item(Material.BOOK,"&fList Arenas","&7/adpvp arena list"));
        inv.setItem(16,item(Material.BARRIER,"&cDelete Arena","&7/adpvp arena delete <name>"));
        inv.setItem(22,item(Material.ARROW,"&fBack"));p.openInventory(inv);
    }
    private void openAdmin(Player p) {
        Inventory inv=Bukkit.createInventory(null,36,ADMIN_TITLE); fill(inv);
        inv.setItem(10,item(Material.COMPASS,"&6Selector Spawn","&7Set to your current location"));
        inv.setItem(12,item(Material.IRON_SWORD,"&6Arena Spawns","&7Use /adpvp <mode> setspawn1|setspawn2"));
        inv.setItem(14,item(Material.REDSTONE_TORCH,"&6Open-World PvP: "+(openWorldPvp?"&aON":"&cOFF"),"&7Click to toggle non-match PvP"));
        inv.setItem(16,item(Material.CLOCK,"&6Tournament / Event","&7Use /adpvp event start <mode>"));
        inv.setItem(22,item(Material.BOOK,"&fReload Config","&7Reload config and mode definitions"));
        inv.setItem(28,item(Material.CHEST,"&6&lMode Default Kits","&7Customize the shared kit for every mode"));
        inv.setItem(24,item(Material.NETHER_STAR,"&6&lAdvanced Settings","&7Season, rewards and ranked controls"));
        inv.setItem(26,item(Material.ENDER_EYE,"&6&lPrivate Arenas","&7Manage named arena spawn pairs"));
        inv.setItem(31,item(Material.BARRIER,"&cClose"));
        p.openInventory(inv);
    }
    private Inventory builtInKit(String mode) {
        Inventory inv=Bukkit.createInventory(null,54,"AdPVP Kit Template");
        switch(mode) {
            case "axe" -> {inv.addItem(new ItemStack(Material.IRON_AXE),new ItemStack(Material.SHIELD),new ItemStack(Material.COOKED_BEEF,16));inv.setItem(45,new ItemStack(Material.IRON_HELMET));inv.setItem(46,new ItemStack(Material.IRON_CHESTPLATE));inv.setItem(47,new ItemStack(Material.IRON_LEGGINGS));inv.setItem(48,new ItemStack(Material.IRON_BOOTS));}
            case "sword" -> {inv.addItem(new ItemStack(Material.IRON_SWORD),new ItemStack(Material.GOLDEN_APPLE,3),new ItemStack(Material.COOKED_BEEF,16));inv.setItem(45,new ItemStack(Material.IRON_HELMET));inv.setItem(46,new ItemStack(Material.IRON_CHESTPLATE));inv.setItem(47,new ItemStack(Material.IRON_LEGGINGS));inv.setItem(48,new ItemStack(Material.IRON_BOOTS));}
            case "crystal" -> inv.addItem(new ItemStack(Material.OBSIDIAN,64),new ItemStack(Material.END_CRYSTAL,64),new ItemStack(Material.TOTEM_OF_UNDYING),new ItemStack(Material.NETHERITE_SWORD),new ItemStack(Material.END_ROD));
            case "uhc" -> {inv.addItem(new ItemStack(Material.DIAMOND_SWORD),new ItemStack(Material.BOW),new ItemStack(Material.ARROW,32),new ItemStack(Material.GOLDEN_APPLE,6),new ItemStack(Material.COBBLESTONE,64),new ItemStack(Material.COOKED_BEEF,16));inv.setItem(45,new ItemStack(Material.DIAMOND_HELMET));inv.setItem(46,new ItemStack(Material.DIAMOND_CHESTPLATE));inv.setItem(47,new ItemStack(Material.DIAMOND_LEGGINGS));inv.setItem(48,new ItemStack(Material.DIAMOND_BOOTS));}
            case "boxing" -> {inv.addItem(new ItemStack(Material.STICK));inv.setItem(45,new ItemStack(Material.LEATHER_HELMET));inv.setItem(46,new ItemStack(Material.LEATHER_CHESTPLATE));inv.setItem(47,new ItemStack(Material.LEATHER_LEGGINGS));inv.setItem(48,new ItemStack(Material.LEATHER_BOOTS));}
            case "mace" -> inv.addItem(new ItemStack(Material.MACE),new ItemStack(Material.WIND_CHARGE,16),new ItemStack(Material.ELYTRA));
            case "spear" -> inv.addItem(new ItemStack(Material.TRIDENT),new ItemStack(Material.SHIELD),new ItemStack(Material.COOKED_BEEF,16));
        }
        return inv;
    }
    private ItemStack[] defaultContents(String mode) {
        String base="admin-kits."+mode;
        if(players.contains(base+".contents"))return readItems(players.getList(base+".contents"),36);
        Inventory template=builtInKit(mode);ItemStack[] out=new ItemStack[36];
        for(int i=0;i<36;i++)out[i]=template.getItem(i);
        return out;
    }
    private ItemStack[] defaultArmor(String mode) {
        String base="admin-kits."+mode;
        if(players.contains(base+".armor"))return readItems(players.getList(base+".armor"),4);
        Inventory template=builtInKit(mode);ItemStack[] out=new ItemStack[4];
        for(int i=0;i<4;i++)out[i]=template.getItem(45+i);
        return out;
    }
    private void openAdminKitModes(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,KIT_MODE_TITLE);fill(inv);
        int[] slots={10,11,12,13,14,15,16};
        Material[] icons={Material.IRON_AXE,Material.IRON_SWORD,Material.END_CRYSTAL,Material.GOLDEN_APPLE,Material.LEATHER_CHESTPLATE,Material.MACE,Material.TRIDENT};
        for(int i=0;i<modeIds.size();i++)inv.setItem(slots[i],item(icons[i],"&6&l"+modeIds.get(i).toUpperCase(Locale.ROOT)+" Default Kit","&7Click to edit shared kit"));
        inv.setItem(22,item(Material.ARROW,"&fBack","&7Return to Admin GUI"));p.openInventory(inv);
    }
    private void openAdminKitEditor(Player p,String mode) {
        Inventory inv=Bukkit.createInventory(null,54,DEFAULT_KIT_PREFIX+mode.toUpperCase(Locale.ROOT));
        ItemStack[] contents=defaultContents(mode),armor=defaultArmor(mode);
        for(int i=0;i<36;i++)if(contents[i]!=null)inv.setItem(i,contents[i]);
        for(int i=0;i<4;i++)if(armor[i]!=null)inv.setItem(45+i,armor[i]);
        inv.setItem(49,item(Material.PAPER,"&fArmor Slots","&7Helmet, chestplate, leggings, boots"));
        inv.setItem(51,item(Material.REDSTONE,"&cReset Built-in Kit","&7Restore the original starter kit"));
        inv.setItem(53,item(Material.LIME_DYE,"&a&lSAVE DEFAULT","&7Save the shared server kit"));
        p.openInventory(inv);
    }
    private void saveAdminKitEditor(Player p,Inventory inv,String mode) {
        String base="admin-kits."+mode;ItemStack[] contents=new ItemStack[36],armor=new ItemStack[4];
        for(int i=0;i<36;i++)contents[i]=inv.getItem(i);
        for(int i=0;i<4;i++)armor[i]=inv.getItem(45+i);
        players.set(base+".contents",contents);players.set(base+".armor",armor);savePlayers();
        tell(p,"&aShared "+mode+" default kit saved. New matches will use it.");
    }
    private void openKitEditor(Player p,String mode) {
        if(matches.containsKey(p.getUniqueId())||spectators.containsKey(p.getUniqueId())){tell(p,"&cYou cannot edit kits during a match or while spectating.");return;}
        Inventory inv=Bukkit.createInventory(null,54,KIT_PREFIX+mode.toUpperCase(Locale.ROOT));
        String base=p.getUniqueId()+".kits."+mode;
        ItemStack[] contents=players.contains(base+".contents")?readItems(players.getList(base+".contents"),36):defaultContents(mode);
        ItemStack[] armor=players.contains(base+".armor")?readItems(players.getList(base+".armor"),4):defaultArmor(mode);
        for(int i=0;i<36;i++)if(contents[i]!=null)inv.setItem(i,contents[i]);
        for(int i=0;i<4;i++)if(armor[i]!=null)inv.setItem(45+i,armor[i]);
        inv.setItem(49,item(Material.PAPER,"&fArmor Slots","&7Helmet, chestplate, leggings, boots"));
        inv.setItem(51,item(Material.REDSTONE,"&cReset to Default","&7Copy the current admin default kit"));
        inv.setItem(53,item(Material.LIME_DYE,"&a&lSAVE KIT","&7Save this mode's personal kit"));
        p.openInventory(inv);
    }
    private void saveKitEditor(Player p,Inventory inv,String mode) {
        String path=p.getUniqueId()+".kits."+mode;
        ItemStack[] contents=new ItemStack[36], armor=new ItemStack[4];
        for(int i=0;i<36;i++)contents[i]=inv.getItem(i);
        for(int i=0;i<4;i++)armor[i]=inv.getItem(45+i);
        players.set(path+".contents",contents); players.set(path+".armor",armor); savePlayers();
        tell(p,"&a"+mode+" kit saved.");
    }
    private ItemStack[] readItems(List<?> list,int size) {
        ItemStack[] out=new ItemStack[size]; if(list==null)return out;
        for(int i=0;i<Math.min(size,list.size());i++)if(list.get(i) instanceof ItemStack stack)out[i]=stack;
        return out;
    }
    private void snapshot(Player p) {
        String base=p.getUniqueId()+".session.";
        players.set(base+"contents",p.getInventory().getStorageContents());
        players.set(base+"armor",p.getInventory().getArmorContents());
        players.set(base+"offhand",p.getInventory().getItemInOffHand());
        players.set(base+"ender",p.getEnderChest().getContents());
        players.set(base+"level",p.getLevel()); players.set(base+"exp",p.getExp());
        players.set(base+"totalExp",p.getTotalExperience()); players.set(base+"gamemode",p.getGameMode().name());
        players.set(base+"health",p.getHealth()); players.set(base+"food",p.getFoodLevel());
        players.set(base+"saturation",p.getSaturation());players.set(base+"allowFlight",p.getAllowFlight());players.set(base+"flying",p.isFlying());
        Location l=p.getLocation();
        players.set(base+"location",l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ()+","+l.getYaw()+","+l.getPitch());
        players.set(p.getUniqueId()+".active","session");
        savePlayers();
    }
    private void restore(Player p,boolean quiet) {
        UUID id=p.getUniqueId(); String base=id+".session.";
        if(!players.contains(base+"contents")) { active.remove(id); players.set(id+".active",null); savePlayers(); return; }
        restoring.add(id);
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setStorageContents(readItems(players.getList(base+"contents"),36));
        p.getInventory().setArmorContents(readItems(players.getList(base+"armor"),4));
        Object off=players.get(base+"offhand"); p.getInventory().setItemInOffHand(off instanceof ItemStack s?s:null);
        p.getEnderChest().setContents(readItems(players.getList(base+"ender"),27));
        p.setLevel(players.getInt(base+"level")); p.setExp((float)players.getDouble(base+"exp"));
        p.setTotalExperience(players.getInt(base+"totalExp"));
        p.setFoodLevel(players.getInt(base+"food",20)); p.setSaturation((float)players.getDouble(base+"saturation",5));
        try { p.setGameMode(GameMode.valueOf(players.getString(base+"gamemode","SURVIVAL"))); } catch(Exception ignored){}
        boolean allowFlight=players.getBoolean(base+"allowFlight",false);p.setAllowFlight(allowFlight);if(allowFlight)p.setFlying(players.getBoolean(base+"flying",false));
        double health=players.getDouble(base+"health",20);
        double max=Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue();
        p.setHealth(Math.max(1,Math.min(health,max)));
        String raw=players.getString(base+"location");
        players.set(id+".session",null); players.set(id+".active",null); active.remove(id);
        savePlayers();
        Location back=parseLocation(raw);
        if(back!=null)p.teleport(back);
        if(!quiet)tell(p,"&aReturned to your original inventory and location.");
        Bukkit.getScheduler().runTaskLater(this,()->restoring.remove(id),2L);
    }
    private Location parseLocation(String raw) {
        if(raw==null)return null; String[] a=raw.split(",");
        if(a.length<6)return null; World w=Bukkit.getWorld(a[0]); if(w==null)return null;
        try{return new Location(w,Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]),Float.parseFloat(a[4]),Float.parseFloat(a[5]));}
        catch(Exception ex){return null;}
    }
    private void enterSession(Player p,String mode) {
        UUID id=p.getUniqueId();
        if(!active.containsKey(id))snapshot(p);
        active.put(id,mode); players.set(id+".active",mode); savePlayers();
        p.closeInventory(); p.getInventory().clear(); p.getInventory().setArmorContents(new ItemStack[4]);
        p.getEnderChest().clear(); p.setLevel(0); p.setExp(0); p.setTotalExperience(0);
        p.setGameMode(GameMode.SURVIVAL); p.setHealth(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue());
        p.setFoodLevel(20); p.setSaturation(20);
    }
    private void applyKit(Player p,String mode) {
        String base=p.getUniqueId()+".kits."+mode;
        if(players.contains(base+".contents")) {
            p.getInventory().setStorageContents(readItems(players.getList(base+".contents"),36));
            p.getInventory().setArmorContents(readItems(players.getList(base+".armor"),4));
            return;
        }
        String shared="admin-kits."+mode;
        if(players.contains(shared+".contents")) {
            p.getInventory().setStorageContents(readItems(players.getList(shared+".contents"),36));
            p.getInventory().setArmorContents(readItems(players.getList(shared+".armor"),4));
            return;
        }
        p.getInventory().clear(); p.getInventory().setArmorContents(new ItemStack[4]);
        switch(mode) {
            case "axe" -> {p.getInventory().addItem(new ItemStack(Material.IRON_AXE),new ItemStack(Material.SHIELD),new ItemStack(Material.COOKED_BEEF,16));p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));}
            case "sword" -> {p.getInventory().addItem(new ItemStack(Material.IRON_SWORD),new ItemStack(Material.GOLDEN_APPLE,3),new ItemStack(Material.COOKED_BEEF,16));p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));}
            case "crystal" -> {p.getInventory().addItem(new ItemStack(Material.OBSIDIAN,64),new ItemStack(Material.END_CRYSTAL,64),new ItemStack(Material.TOTEM_OF_UNDYING),new ItemStack(Material.NETHERITE_SWORD),new ItemStack(Material.END_ROD));}
            case "uhc" -> {p.getInventory().addItem(new ItemStack(Material.DIAMOND_SWORD),new ItemStack(Material.BOW),new ItemStack(Material.ARROW,32),new ItemStack(Material.GOLDEN_APPLE,6),new ItemStack(Material.COBBLESTONE,64),new ItemStack(Material.COOKED_BEEF,16));p.getInventory().setHelmet(new ItemStack(Material.DIAMOND_HELMET));p.getInventory().setChestplate(new ItemStack(Material.DIAMOND_CHESTPLATE));p.getInventory().setLeggings(new ItemStack(Material.DIAMOND_LEGGINGS));p.getInventory().setBoots(new ItemStack(Material.DIAMOND_BOOTS));}
            case "boxing" -> {p.getInventory().addItem(new ItemStack(Material.STICK));p.getInventory().setHelmet(new ItemStack(Material.LEATHER_HELMET));p.getInventory().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));p.getInventory().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));p.getInventory().setBoots(new ItemStack(Material.LEATHER_BOOTS));}
            case "mace" -> {p.getInventory().addItem(new ItemStack(Material.MACE),new ItemStack(Material.WIND_CHARGE,16),new ItemStack(Material.ELYTRA));}
            case "spear" -> {p.getInventory().addItem(new ItemStack(Material.TRIDENT),new ItemStack(Material.SHIELD),new ItemStack(Material.COOKED_BEEF,16));}
        }
    }
    private void queue(Player p,String mode) {
        if(!modeIds.contains(mode)){tell(p,"&cUnknown mode.");return;}
        if(matches.containsKey(p.getUniqueId())){tell(p,"&cYou are already in a match.");return;}
        if(active.containsKey(p.getUniqueId())){tell(p,"&cLeave your current session first with /adpvp leave.");return;}
        Location one=location(modePath(mode)+".spawn1"),two=location(modePath(mode)+".spawn2");
        if(one==null||two==null){tell(p,"&cArena not configured. An admin must set both spawn points for "+mode+".");return;}
        enterSession(p,mode);
        Deque<UUID> q=queues.computeIfAbsent(mode,k->new ArrayDeque<>());
        q.remove(p.getUniqueId()); q.addLast(p.getUniqueId());
        tell(p,"&eQueued for "+modeName(mode)+"&e. Waiting for an opponent... &7(/adpvp leave to cancel)");
        p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,0.8f,1.2f);
        matchNext(mode);
    }
    private void matchNext(String mode) {
        Deque<UUID> q=queues.get(mode); if(q==null)return;
        while(q.size()>=2) {
            UUID a=q.pollFirst(),b=q.pollFirst();
            Player p1=Bukkit.getPlayer(a),p2=Bukkit.getPlayer(b);
            if(p1==null||p2==null)continue;
            startMatch(p1,p2,mode);
        }
    }
    private void startMatch(Player a,Player b,String mode) { startMatch(a,b,mode,false,1); }
    private void startMatch(Player a,Player b,String mode,boolean eventMatch) { startMatch(a,b,mode,eventMatch,1); }
    private void startMatch(Player a,Player b,String mode,boolean eventMatch,int bestOf) { startMatch(a,b,mode,eventMatch,bestOf,null); }
    private void startMatch(Player a,Player b,String mode,boolean eventMatch,int bestOf,String arena) {
        Match match=new Match(a.getUniqueId(),b.getUniqueId(),mode,eventMatch,bestOf,arena);
        matches.put(match.a,match); matches.put(match.b,match);
        active.put(match.a,mode); active.put(match.b,mode);
        Location s1=matchLocation(match,"spawn1"),s2=matchLocation(match,"spawn2");
        if(s1!=null)a.teleport(s1); if(s2!=null)b.teleport(s2);
        for(Player p:List.of(a,b)) {
            p.setGameMode(GameMode.SURVIVAL); p.setHealth(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue());
            p.setFoodLevel(20); p.setSaturation(20); p.setFireTicks(0); p.setFallDistance(0);
            applyKit(p,mode); p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,0.7f,1.4f);
        }
        tell(a,"&aMatch found! Opponent: &f"+b.getName()+" &7| &e"+mode+(bestOf>1?" &8| &6Best of "+bestOf:""));
        tell(b,"&aMatch found! Opponent: &f"+a.getName()+" &7| &e"+mode+(bestOf>1?" &8| &6Best of "+bestOf:""));
        a.sendTitle("§6§lFIGHT!","§f"+b.getName(),5,35,10);
        b.sendTitle("§6§lFIGHT!","§f"+a.getName(),5,35,10);
    }
    private void finishMatch(Match m,UUID winner,String reason) {
        Player a=Bukkit.getPlayer(m.a),b=Bukkit.getPlayer(m.b);
        if(winner!=null && m.bestOf>1 && a!=null && b!=null) {
            if(winner.equals(m.a))m.winsA++;else m.winsB++;
            int needed=(m.bestOf/2)+1;
            if(m.winsA<needed && m.winsB<needed) {
                lastHit.remove(m.a);lastHit.remove(m.b);m.hitsA=0;m.hitsB=0;
                for(Player p:List.of(a,b)) {
                    p.getInventory().clear();p.getInventory().setArmorContents(new ItemStack[4]);
                    p.setHealth(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue());
                    p.setFoodLevel(20);p.setSaturation(20);p.setFireTicks(0);p.setFallDistance(0);
                }
                Location s1=matchLocation(m,"spawn1"),s2=matchLocation(m,"spawn2");
                if(s1!=null)a.teleport(s1);if(s2!=null)b.teleport(s2);
                applyKit(a,m.mode);applyKit(b,m.mode);
                String score=m.winsA+"-"+m.winsB;
                tell(a,"&eRound complete: &6"+score+" &8| &fFirst to "+needed+" wins.");
                tell(b,"&eRound complete: &6"+score+" &8| &fFirst to "+needed+" wins.");
                a.sendTitle("§6§lNEXT ROUND","§fSeries "+score,5,30,10);
                b.sendTitle("§6§lNEXT ROUND","§fSeries "+score,5,30,10);
                return;
            }
            reason=reason+" Series: "+m.winsA+"-"+m.winsB;
        }
        for(UUID id:m.all()){matches.remove(id);lastHit.remove(id);}
        if(winner!=null) {
            List<UUID> winning=m.teamA.contains(winner)?m.teamA:m.teamB;
            List<UUID> losing=m.teamA.contains(winner)?m.teamB:m.teamA;
            for(int i=0;i<winning.size();i++) {
                UUID wid=winning.get(i),lid=losing.get(i%losing.size());updateResult(wid,lid);
                Player wp=Bukkit.getPlayer(wid),lp=Bukkit.getPlayer(lid);
                if(wp!=null){tell(wp,"&aVictory! &7"+reason);wp.sendTitle("§a§lVICTORY","§7"+reason,5,45,10);wp.playSound(wp.getLocation(),Sound.UI_TOAST_CHALLENGE_COMPLETE,1,1);}
                if(lp!=null){tell(lp,"&cDefeat. &7"+reason);lp.sendTitle("§c§lDEFEAT","§7"+reason,5,45,10);}
            }
        } else {
            if(a!=null)tell(a,"&eMatch ended: "+reason);
            if(b!=null)tell(b,"&eMatch ended: "+reason);
        }
        for(UUID id:m.all()) {Player p=Bukkit.getPlayer(id);if(p!=null)restore(p,true);}
        if(m.eventMatch && eventMode!=null && winner!=null) {
            eventPlayers.add(winner);
            boolean another=matches.values().stream().anyMatch(x->x.eventMatch);
            if(!another) {
                if(eventPlayers.size()==1) {
                    UUID champion=eventPlayers.iterator().next();
                    Player cp=Bukkit.getPlayer(champion);
                    Bukkit.broadcastMessage(PREFIX+c("&6Event champion: &f"+(cp==null?"Unknown":cp.getName())+"&6!"));
                    eventPlayers.clear(); eventMode=null;
                } else if(eventPlayers.size()>=2) Bukkit.broadcastMessage(PREFIX+c("&eEvent round complete. Admin: run /adpvp event round for the next round."));
            }
        }
        for(UUID sid:new ArrayList<>(spectators.keySet())) {
            if(m.all().contains(spectators.get(sid))) {
                Player sp=Bukkit.getPlayer(sid); spectators.remove(sid);
                if(sp!=null)restore(sp,true);
            }
        }
    }
    private void updateResult(UUID winner,UUID loser) {
        String w=winner.toString(),l=loser.toString();
        int winnerElo=players.getInt(w+".stats.elo",1000), loserElo=players.getInt(l+".stats.elo",1000);
        double expectedWinner=1.0/(1.0+Math.pow(10.0,(loserElo-winnerElo)/400.0));
        int change=(int)Math.round(32.0*(1.0-expectedWinner));
        players.set(w+".stats.wins",players.getInt(w+".stats.wins")+1);
        players.set(l+".stats.losses",players.getInt(l+".stats.losses")+1);
        players.set(w+".stats.elo",winnerElo+change);
        players.set(l+".stats.elo",Math.max(0,loserElo-change));
        savePlayers();
    }
    private void leave(Player p,boolean quiet) {
        UUID id=p.getUniqueId();
        Match match=matches.get(id);
        if(match!=null){finishMatch(match,match.opponent(id),"Opponent left / match forfeited.");return;}
        for(Deque<UUID> q:queues.values())q.remove(id);
        Challenge outgoing=challenges.remove(id);
        challenges.entrySet().removeIf(e->e.getValue().from().equals(id));
        spectators.remove(id);
        if(active.containsKey(id))restore(p,quiet);
        if(!quiet)tell(p,"&aYou left AdPVP.");
    }
    private void challenge(Player from,Player target,String mode) { challenge(from,target,mode,1); }
    private void challenge(Player from,Player target,String mode,int bestOf) { challenge(from,target,mode,bestOf,null); }
    private void challenge(Player from,Player target,String mode,int bestOf,String arena) {
        if(from.equals(target)){tell(from,"&cYou cannot duel yourself.");return;}
        if(!modeIds.contains(mode)){tell(from,"&cUnknown mode.");return;}
        if(matches.containsKey(from.getUniqueId())||matches.containsKey(target.getUniqueId())||active.containsKey(from.getUniqueId())||active.containsKey(target.getUniqueId())){tell(from,"&cOne of the players is already busy.");return;}
        Location one=arenaLocation(arena,"spawn1"),two=arenaLocation(arena,"spawn2");
        if(arena!=null&&(one==null||two==null)){tell(from,"&cPrivate arena not found or missing a spawn.");return;}
        if(one==null||two==null){one=location(modePath(mode)+".spawn1");two=location(modePath(mode)+".spawn2");}
        if(one==null||two==null){tell(from,"&cThis arena is not configured yet.");return;}
        challenges.put(target.getUniqueId(),new Challenge(from.getUniqueId(),mode,System.currentTimeMillis(),bestOf,arena));
        tell(from,"&aDuel request sent to "+target.getName()+".");
        tell(target,"&e"+from.getName()+" challenged you to "+modeName(mode)+(bestOf>1?" (Best of "+bestOf+")":"")+"&e. Use &f/adpvp accept");
        target.playSound(target.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,1,1.3f);
    }
    private void accept(Player target) {
        Challenge c=challenges.remove(target.getUniqueId());
        if(c==null||System.currentTimeMillis()-c.created()>120000){tell(target,"&cNo active duel request.");return;}
        Player from=Bukkit.getPlayer(c.from());
        if(from==null||!from.isOnline()){tell(target,"&cThe challenger is no longer online.");return;}
        if(active.containsKey(target.getUniqueId())||active.containsKey(from.getUniqueId())){tell(target,"&cA player is busy.");return;}
        enterSession(from,c.mode()); enterSession(target,c.mode()); startMatch(from,target,c.mode(),false,c.bestOf(),c.arena());
    }
    public boolean isInMatch(UUID id) { return matches.containsKey(id); }
    public boolean startTeamMatch(List<UUID> teamA,List<UUID> teamB,String mode) {
        if(teamA==null||teamB==null||teamA.isEmpty()||teamA.size()!=teamB.size()||!modeIds.contains(mode))return false;
        Location one=location(modePath(mode)+".spawn1"),two=location(modePath(mode)+".spawn2");if(one==null||two==null)return false;
        List<Player> playersA=new ArrayList<>(),playersB=new ArrayList<>();
        for(UUID id:teamA){Player p=Bukkit.getPlayer(id);if(p==null||active.containsKey(id))return false;playersA.add(p);}
        for(UUID id:teamB){Player p=Bukkit.getPlayer(id);if(p==null||active.containsKey(id))return false;playersB.add(p);}
        Match m=new Match(teamA.get(0),teamB.get(0),mode,false,1,null,teamA,teamB);
        for(Player p:playersA){enterSession(p,mode);matches.put(p.getUniqueId(),m);}
        for(Player p:playersB){enterSession(p,mode);matches.put(p.getUniqueId(),m);}
        for(int i=0;i<playersA.size();i++){Player p=playersA.get(i);p.teleport(one.clone().add((i%2)*1.5,0,(i/2)*1.5));p.setHealth(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue());p.setFoodLevel(20);p.setSaturation(20);applyKit(p,mode);tell(p,"&aTeam match started! Opponents: &f"+String.join(", ",playersB.stream().map(Player::getName).toList()));}
        for(int i=0;i<playersB.size();i++){Player p=playersB.get(i);p.teleport(two.clone().add((i%2)*1.5,0,(i/2)*1.5));p.setHealth(Objects.requireNonNull(p.getAttribute(Attribute.MAX_HEALTH)).getValue());p.setFoodLevel(20);p.setSaturation(20);applyKit(p,mode);tell(p,"&aTeam match started! Opponents: &f"+String.join(", ",playersA.stream().map(Player::getName).toList()));}
        for(Player p:playersA)p.sendTitle("§6§lTEAM FIGHT","§f"+playersA.size()+"v"+playersB.size(),5,35,10);
        for(Player p:playersB)p.sendTitle("§6§lTEAM FIGHT","§f"+playersA.size()+"v"+playersB.size(),5,35,10);
        return true;
    }

    public void playReplay(Player viewer,List<String> frames) {
        if(frames==null||frames.isEmpty()){tell(viewer,"&cReplay has no frames.");return;}
        UUID id=viewer.getUniqueId();
        if(active.containsKey(id)){tell(viewer,"&cLeave your current AdPVP session first.");return;}
        snapshot(viewer);active.put(id,"replay");players.set(id+".active","replay");savePlayers();
        viewer.setGameMode(GameMode.SPECTATOR);viewer.setAllowFlight(true);viewer.setFlying(true);
        final int[] index={0};
        Bukkit.getScheduler().runTaskTimer(this,task->{
            if(!viewer.isOnline()||!active.containsKey(id)){task.cancel();return;}
            if(index[0]>=frames.size()){task.cancel();restore(viewer,false);return;}
            Location frame=parseLocation(frames.get(index[0]++));if(frame!=null)viewer.teleport(frame);
        },1L,2L);
        tell(viewer,"&aReplay playback started. It will restore your session automatically.");
    }
    private void stats(Player p) {
        String id=p.getUniqueId().toString();
        tell(p,"&6&lYOUR RANKED PROFILE");
        tell(p,"&fELO: &6"+players.getInt(id+".stats.elo",1000)+" &8| &fWins: &a"+players.getInt(id+".stats.wins")+" &8| &fLosses: &c"+players.getInt(id+".stats.losses"));
        int kills=players.getInt(id+".stats.kills"),deaths=players.getInt(id+".stats.deaths");
        double kd=deaths==0?kills:(double)kills/deaths;
        tell(p,"&fKills: &a"+kills+" &8| &fDeaths: &c"+deaths+" &8| &fK/D: &e"+String.format(Locale.US,"%.2f",kd));
    }
    private void leaderboard(Player p) {
        List<String> ids=new ArrayList<>(players.getKeys(false));
        ids.removeIf(id->!id.matches("[0-9a-fA-F-]{36}"));
        ids.sort((a,b)->Integer.compare(players.getInt(b+".stats.elo",1000),players.getInt(a+".stats.elo",1000)));
        tell(p,"&6&lADPVP ELO LEADERBOARD");
        int rank=1;
        for(String id:ids) {
            if(rank>10)break;
            String name=players.getString(id+".last-name","Unknown");
            tell(p,"&e#"+rank+" &f"+name+" &8- &6"+players.getInt(id+".stats.elo",1000)+" ELO");
            rank++;
        }
        if(rank==1)tell(p,"&7No ranked matches recorded yet.");
    }
    private void spectator(Player p,Player target) {
        Match m=matches.get(target.getUniqueId());
        if(m==null){tell(p,"&cThat player is not in a match.");return;}
        UUID id=p.getUniqueId();
        if(active.containsKey(id)&&!spectators.containsKey(id)){tell(p,"&cLeave your current session first.");return;}
        if(!spectators.containsKey(id)) {
            snapshot(p); active.put(id,m.mode); players.set(id+".active",m.mode);savePlayers();
            p.setGameMode(GameMode.SPECTATOR);
        }
        spectators.put(id,target.getUniqueId());p.teleport(target.getLocation());
        tell(p,"&eSpectating "+target.getName()+". Use /adpvp spec next|prev|leave.");
    }
    private void cycleSpectator(Player p,int direction) {
        if(!spectators.containsKey(p.getUniqueId())){tell(p,"&cYou are not spectating.");return;}
        List<UUID> targets=matches.values().stream().map(m->m.a).distinct().filter(id->Bukkit.getPlayer(id)!=null)
                .sorted(Comparator.comparing(id->Bukkit.getPlayer(id).getName(),String.CASE_INSENSITIVE_ORDER)).toList();
        if(targets.isEmpty()){leave(p,false);return;}
        UUID current=spectators.get(p.getUniqueId());int at=targets.indexOf(current);
        int next=at<0?0:Math.floorMod(at+direction,targets.size());
        Player target=Bukkit.getPlayer(targets.get(next));
        if(target!=null)spectator(p,target);
    }
    private void startEvent(String mode,Player admin) {
        if(!modeIds.contains(mode)){tell(admin,"&cUnknown mode.");return;}
        if(location(modePath(mode)+".spawn1")==null||location(modePath(mode)+".spawn2")==null){tell(admin,"&cSet both arena spawns first.");return;}
        eventMode=mode;eventPlayers.clear();Bukkit.broadcastMessage(PREFIX+c("&6"+admin.getName()+" started a "+mode+" event! Join with /adpvp event join."));
    }
    private void joinEvent(Player p) {
        if(eventMode==null){tell(p,"&cNo event is currently open.");return;}
        if(active.containsKey(p.getUniqueId())){tell(p,"&cLeave your current session first.");return;}
        eventPlayers.add(p.getUniqueId());tell(p,"&aJoined the event. Players: "+eventPlayers.size());
    }
    private void startEventRound() {
        if(eventMode==null)return;
        List<UUID> entrants=new ArrayList<>(eventPlayers);eventPlayers.clear();
        entrants.removeIf(id->Bukkit.getPlayer(id)==null);
        if(entrants.size()<2){Bukkit.broadcastMessage(PREFIX+c("&cEvent cancelled: not enough players."));eventMode=null;return;}
        Collections.shuffle(entrants);
        for(int i=0;i+1<entrants.size();i+=2) {
            Player a=Bukkit.getPlayer(entrants.get(i)),b=Bukkit.getPlayer(entrants.get(i+1));
            if(a!=null&&b!=null&&!active.containsKey(a.getUniqueId())&&!active.containsKey(b.getUniqueId())) {
                enterSession(a,eventMode);enterSession(b,eventMode);startMatch(a,b,eventMode,true);
            }
        }
        if(entrants.size()%2==1) {
            UUID bye=entrants.get(entrants.size()-1);eventPlayers.add(bye);
            Player p=Bukkit.getPlayer(bye);if(p!=null)tell(p,"&eYou received a bye to the next event round.");
        }
        Bukkit.broadcastMessage(PREFIX+c("&eEvent round started. Remaining byes: "+eventPlayers.size()));
    }

    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if(command.getName().equalsIgnoreCase("advocate")) {
            if(!player(sender))return true; if(!admin(sender))return true;
            Player p=(Player)sender;
            if(args.length==1&&args[0].equalsIgnoreCase("setspawn")){setLocation("settings.selector-spawn",p.getLocation());tell(p,"&aSelector spawn saved.");}
            else tell(p,"&cUsage: /advocate setspawn");
            return true;
        }
        if(args.length==0||args[0].equalsIgnoreCase("gui")){if(player(sender))openModes((Player)sender);return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("advanced")) return advancedSystems.handle(sender,args);
        if(sub.equals("admin")){if(player(sender)&&admin(sender))openAdmin((Player)sender);return true;}
        if(sub.equals("leave")){if(player(sender))leave((Player)sender,false);return true;}
        if(sub.equals("spawn")){if(player(sender)){Location l=location("settings.selector-spawn");if(l==null)tell(sender,"&cSelector spawn is not set.");else ((Player)sender).teleport(l);}return true;}
        if(sub.equals("accept")){if(player(sender))accept((Player)sender);return true;}
        if(sub.equals("stats")){if(player(sender))stats((Player)sender);return true;}
        if(sub.equals("top")||sub.equals("leaderboard")){if(player(sender))leaderboard((Player)sender);return true;}
        if(sub.equals("spectate")){if(player(sender)&&args.length>1){Player t=Bukkit.getPlayerExact(args[1]);if(t==null)tell(sender,"&cPlayer not found.");else spectator((Player)sender,t);}else tell(sender,"&cUsage: /adpvp spectate <player>");return true;}
        if(sub.equals("spec")) {
            if(!player(sender))return true;Player p=(Player)sender;
            if(args.length<2){tell(p,"&eUse /adpvp spec <next|prev|leave>.");return true;}
            switch(args[1].toLowerCase(Locale.ROOT)) {
                case "next" -> cycleSpectator(p,1);
                case "prev" -> cycleSpectator(p,-1);
                case "leave" -> {if(spectators.containsKey(p.getUniqueId()))leave(p,false);else tell(p,"&cYou are not spectating.");}
                default -> tell(p,"&eUse /adpvp spec <next|prev|leave>.");
            }
            return true;
        }
        if(sub.equals("duel")){if(player(sender)&&args.length>2){Player t=Bukkit.getPlayerExact(args[1]);if(t==null)tell(sender,"&cPlayer not found.");else {int best=1;String arena=null;if(args.length>3){try{best=Integer.parseInt(args[3]);}catch(NumberFormatException ignored){arena=args[3];}}if(args.length>4)arena=args[4];if(best!=1&&best!=3&&best!=5){tell(sender,"&cSeries must be 1, 3 or 5.");return true;}challenge((Player)sender,t,args[2].toLowerCase(Locale.ROOT),best,arena);}}else tell(sender,"&cUsage: /adpvp duel <player> <mode> [1|3|5] [arena]");return true;}
        if(sub.equals("arena")) {
            if(!admin(sender))return true;
            if(args.length==2&&args[1].equalsIgnoreCase("list")) {
                var sec=getConfig().getConfigurationSection("arenas");tell(sender,"&6Private arenas:");
                if(sec==null||sec.getKeys(false).isEmpty())tell(sender,"&7None configured.");
                else for(String name:sec.getKeys(false))tell(sender,"&e"+name+" &8| &fSpawn 1: "+(arenaLocation(name,"spawn1")!=null?"&aSET":"&cMISSING")+" &8| &fSpawn 2: "+(arenaLocation(name,"spawn2")!=null?"&aSET":"&cMISSING"));
            } else if(args.length==4&&args[1].equalsIgnoreCase("set")&&(args[3].equals("1")||args[3].equals("2"))&&player(sender)) {
                String name=args[2].toLowerCase(Locale.ROOT);if(!name.matches("[a-z0-9_-]{2,24}")){tell(sender,"&cName must be 2-24 letters, numbers, _ or -.");return true;}
                setLocation("arenas."+name+".spawn"+args[3],((Player)sender).getLocation());tell(sender,"&aSaved "+name+" spawn "+args[3]+".");
            } else if(args.length==3&&args[1].equalsIgnoreCase("delete")) {
                getConfig().set("arenas."+args[2].toLowerCase(Locale.ROOT),null);saveConfig();tell(sender,"&eArena deleted: "+args[2]);
            } else tell(sender,"&eUse /adpvp arena list | set <name> <1|2> | delete <name>");
            return true;
        }
        if(sub.equals("kitadmin")) {
            if(!player(sender)||!admin(sender))return true;
            if(args.length<2||!modeIds.contains(args[1].toLowerCase(Locale.ROOT))){tell(sender,"&cUsage: /adpvp kitadmin <mode>");return true;}
            openAdminKitEditor((Player)sender,args[1].toLowerCase(Locale.ROOT));return true;
        }
        if(sub.equals("kit")) {
            if(!player(sender))return true;Player p=(Player)sender;String mode=active.get(p.getUniqueId());
            if(mode==null){tell(p,"&cJoin a mode first.");return true;}
            if(matches.containsKey(p.getUniqueId())||spectators.containsKey(p.getUniqueId())){tell(p,"&cYou cannot edit kits during a match or while spectating.");return true;}
            if(args.length>1&&args[1].equalsIgnoreCase("reset")){players.set(p.getUniqueId()+".kits."+mode,null);savePlayers();applyKit(p,mode);tell(p,"&eYour kit was reset to default.");}
            else openKitEditor(p,mode);
            return true;
        }
        if(sub.equals("selector")){if(!player(sender)||!admin(sender))return true;Player p=(Player)sender;Material mat=Material.matchMaterial(getConfig().getString("settings.selector-item.material","NETHER_STAR"));if(mat==null)mat=Material.NETHER_STAR;ItemStack selector=item(mat,SELECTOR_NAME,"&7Right-click to open AdPVP modes");p.getInventory().addItem(selector);tell(p,"&aMode selector item given.");return true;}
        if(sub.equals("pvp")){if(!admin(sender))return true;if(args.length<2){tell(sender,"&cUsage: /adpvp pvp <on|off>");return true;}openWorldPvp=args[1].equalsIgnoreCase("on");getConfig().set("settings.open-world-pvp",openWorldPvp);saveConfig();tell(sender,"&aOpen-world PvP is now "+(openWorldPvp?"ON":"OFF")+".");return true;}
        if(sub.equals("event")) {
            if(args.length>=2&&args[1].equalsIgnoreCase("join")){if(player(sender))joinEvent((Player)sender);return true;}
            if(!admin(sender))return true;
            if(args.length>=3&&args[1].equalsIgnoreCase("start")){if(!(sender instanceof Player)){tell(sender,"&cThis command can only be used in-game.");return true;}startEvent(args[2].toLowerCase(Locale.ROOT),(Player)sender);return true;}
            if(args.length>=2&&args[1].equalsIgnoreCase("round")){startEventRound();return true;}
            if(args.length>=2&&args[1].equalsIgnoreCase("end")){eventMode=null;eventPlayers.clear();tell(sender,"&eEvent closed.");return true;}
            tell(sender,"&cUsage: /adpvp event start <mode> | round | end");return true;
        }
        if(args.length==2&&(args[1].equalsIgnoreCase("setspawn1")||args[1].equalsIgnoreCase("setspawn2"))) {
            if(!player(sender)||!admin(sender))return true;String mode=args[0].toLowerCase(Locale.ROOT);
            if(!modeIds.contains(mode)){tell(sender,"&cUnknown mode.");return true;}
            Player p=(Player)sender;String point=args[1].toLowerCase(Locale.ROOT).endsWith("1")?"spawn1":"spawn2";
            setLocation(modePath(mode)+"."+point,p.getLocation());tell(p,"&aSaved "+point+" for "+mode+".");return true;
        }
        if(modeIds.contains(sub)){if(player(sender))queue((Player)sender,sub);return true;}
        tell(sender,"&c/adpvp gui|admin|spawn|<mode>|duel|accept|leave|kit|kitadmin|stats|top|spectate|event|pvp|selector");
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args) {
        if(args.length==1)return List.of("gui","admin","spawn","axe","sword","crystal","uhc","boxing","mace","spear","duel","accept","leave","kit","kitadmin","stats","top","spectate","spec","event","pvp","selector","advanced");
        if(args.length==2&&args[0].equalsIgnoreCase("advanced"))return List.of("profile","season","history","replay","rematch","missions","party","shop","cosmetic","top");
        if(args.length==3&&args[0].equalsIgnoreCase("advanced")&&args[1].equalsIgnoreCase("party"))return List.of("create","invite","accept","leave","queue","unqueue");
        if(args.length==4&&args[0].equalsIgnoreCase("advanced")&&args[1].equalsIgnoreCase("party")&&args[2].equalsIgnoreCase("invite"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        if(args.length==4&&args[0].equalsIgnoreCase("advanced")&&args[1].equalsIgnoreCase("party")&&args[2].equalsIgnoreCase("queue"))return modeIds;
        if(args.length==3&&args[0].equalsIgnoreCase("advanced")&&args[1].equalsIgnoreCase("cosmetic"))return List.of("none","flame","happy","endrod");
        if(args.length==2&&args[0].equalsIgnoreCase("kitadmin"))return modeIds;
        if(args.length==2&&args[0].equalsIgnoreCase("duel"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        if(args.length==3&&args[0].equalsIgnoreCase("duel"))return modeIds;
        if(args.length==4&&args[0].equalsIgnoreCase("duel"))return List.of("1","3","5");
        if(args.length==2&&args[0].equalsIgnoreCase("spec"))return List.of("next","prev","leave");
        if(args.length==2&&args[0].equalsIgnoreCase("arena"))return List.of("list","set","delete");
        if(args.length==2&&args[0].equalsIgnoreCase("event"))return List.of("start","join","round","end");
        if(args.length==3&&args[0].equalsIgnoreCase("arena")&&(args[1].equalsIgnoreCase("set")||args[1].equalsIgnoreCase("delete")))return List.of("ranked","practice","private");
        if(args.length==4&&args[0].equalsIgnoreCase("arena")&&args[1].equalsIgnoreCase("set"))return List.of("1","2");
        if(args.length==3&&args[0].equalsIgnoreCase("event")&&args[1].equalsIgnoreCase("start"))return modeIds;
        return Collections.emptyList();
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent e) {
        if(!(e.getWhoClicked() instanceof Player p))return;
        String title=e.getView().getTitle();int raw=e.getRawSlot();
        if(getConfig().getBoolean("settings.protect-selector-inventory",true) && (isSelector(e.getCurrentItem())||isSelector(e.getCursor()))){e.setCancelled(true);return;}
        if(title.equals(ADV_ADMIN_TITLE)) {
            e.setCancelled(true);if(!admin(p)||e.getCurrentItem()==null)return;
            if(raw==10){boolean v=!getConfig().getBoolean("settings.seasonal-elo",true);getConfig().set("settings.seasonal-elo",v);saveConfig();openAdvancedAdmin(p);}
            else if(raw==12){boolean v=!getConfig().getBoolean("settings.daily-missions",true);getConfig().set("settings.daily-missions",v);saveConfig();openAdvancedAdmin(p);}
            else if(raw==22)openAdmin(p);return;
        }
        if(title.equals(ARENA_ADMIN_TITLE)) {e.setCancelled(true);if(!admin(p))return;if(raw==22)openAdmin(p);else if(raw==13){p.closeInventory();p.performCommand("adpvp arena list");}else if(raw==10||raw==16){p.closeInventory();tell(p,"&eUse /adpvp arena set <name> <1|2> or /adpvp arena delete <name>.");}return;}
        if(title.equals(MODE_TITLE)||title.equals(ADMIN_TITLE)){e.setCancelled(true);if(e.getCurrentItem()==null)return;
            if(title.equals(MODE_TITLE)) {
                String[] ids={"axe","sword","crystal","uhc","boxing","mace","spear"};int[] slots={10,11,12,13,14,15,16};
                for(int i=0;i<slots.length;i++)if(raw==slots[i]){p.closeInventory();queue(p,ids[i]);return;}
                if(raw==22){String mode=active.get(p.getUniqueId());if(mode==null)tell(p,"&cJoin a mode first to edit a kit.");else openKitEditor(p,mode);}
                if(raw==26)stats(p);
            } else if(admin(p)) {
                if(raw==10){setLocation("settings.selector-spawn",p.getLocation());tell(p,"&aSelector spawn saved.");}
                else if(raw==14){openWorldPvp=!openWorldPvp;getConfig().set("settings.open-world-pvp",openWorldPvp);saveConfig();openAdmin(p);}
                else if(raw==16)tell(p,"&eUse /adpvp event start <mode> to open an event.");
                else if(raw==22){reloadConfig();openWorldPvp=getConfig().getBoolean("settings.open-world-pvp",true);tell(p,"&aConfig reloaded.");}
                else if(raw==24)openAdvancedAdmin(p);
                else if(raw==26)openArenaAdmin(p);
                else if(raw==28)openAdminKitModes(p);
            }return;
        }
        if(title.equals(KIT_MODE_TITLE)) {
            e.setCancelled(true);
            if(!admin(p)||e.getCurrentItem()==null)return;
            int[] slots={10,11,12,13,14,15,16};
            for(int i=0;i<slots.length;i++)if(raw==slots[i]){openAdminKitEditor(p,modeIds.get(i));return;}
            if(raw==22)openAdmin(p);
            return;
        }
        if(title.startsWith(DEFAULT_KIT_PREFIX)) {
            if(!admin(p)){e.setCancelled(true);return;}
            if(raw<0||raw>=54){if(raw>=54&&e.isShiftClick())e.setCancelled(true);return;}
            if(raw==49||raw==50||raw==52){e.setCancelled(true);return;}
            String mode=title.substring(DEFAULT_KIT_PREFIX.length()).toLowerCase(Locale.ROOT);
            if(raw==51){e.setCancelled(true);players.set("admin-kits."+mode,null);savePlayers();openAdminKitEditor(p,mode);tell(p,"&e"+mode+" default restored to built-in kit.");return;}
            if(raw==53){e.setCancelled(true);saveAdminKitEditor(p,e.getInventory(),mode);p.closeInventory();return;}
            if(raw>=36&&raw<=44)e.setCancelled(true);
            return;
        }
        if(title.startsWith(KIT_PREFIX)) {
            if(getConfig().getBoolean("settings.protect-selector-inventory",true) && (isSelector(e.getCurrentItem())||isSelector(e.getCursor()))){e.setCancelled(true);return;}
            if(raw<0){e.setCancelled(true);return;}
            if(raw>=54){if(e.isShiftClick())e.setCancelled(true);return;}
            if(raw==49||raw==50||raw==52){e.setCancelled(true);return;}
            if(raw==51){e.setCancelled(true);String mode=title.substring(KIT_PREFIX.length()).toLowerCase(Locale.ROOT);players.set(p.getUniqueId()+".kits."+mode,null);savePlayers();p.closeInventory();applyKit(p,mode);tell(p,"&eKit reset to the current admin default.");return;}
            if(raw==53){e.setCancelled(true);String mode=title.substring(KIT_PREFIX.length()).toLowerCase(Locale.ROOT);saveKitEditor(p,e.getInventory(),mode);p.closeInventory();return;}
            if(raw>=36&&raw<=44)e.setCancelled(true);
        }
    }
    @EventHandler public void onInventoryDrag(InventoryDragEvent e) {
        String title=e.getView().getTitle();
        if(title.equals(MODE_TITLE)||title.equals(ADMIN_TITLE)){e.setCancelled(true);return;}
        if(title.equals(KIT_MODE_TITLE)){e.setCancelled(true);return;}
        if(title.startsWith(DEFAULT_KIT_PREFIX))for(int slot:e.getRawSlots())if((slot>=36&&slot<=44)||slot>=49){e.setCancelled(true);return;}
        if(title.startsWith(KIT_PREFIX))for(int slot:e.getRawSlots())if((slot>=36&&slot<=44)||slot>=49){e.setCancelled(true);return;}
    }
    @EventHandler public void onInteract(PlayerInteractEvent e) {
        ItemStack it=e.getItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasDisplayName())return;
        if(SELECTOR_NAME.equals(it.getItemMeta().getDisplayName())){e.setCancelled(true);openModes(e.getPlayer());}
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if(!(e.getEntity() instanceof Player victim))return;
        Player attacker=null;
        if(e.getDamager() instanceof Player p)attacker=p;
        else if(e.getDamager() instanceof org.bukkit.entity.Projectile projectile&&projectile.getShooter() instanceof Player p)attacker=p;
        if(attacker==null)return;
        Match vm=matches.get(victim.getUniqueId()),am=matches.get(attacker.getUniqueId());
        if(vm==null||am==null||vm!=am){
            if(active.containsKey(victim.getUniqueId())||active.containsKey(attacker.getUniqueId())||!openWorldPvp)e.setCancelled(true);
            return;
        }
        if(vm.sameTeam(victim.getUniqueId(),attacker.getUniqueId())){e.setCancelled(true);return;}
        lastHit.put(victim.getUniqueId(),attacker.getUniqueId());
        if(vm.mode.equals("boxing")) {
            if(vm.a.equals(attacker.getUniqueId()))vm.hitsA++;else vm.hitsB++;
            victim.setNoDamageTicks(0);
            if(vm.hitsA>=100||vm.hitsB>=100){finishMatch(vm,attacker.getUniqueId(),"Boxing: 100 hits reached.");e.setCancelled(true);}
        }
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p=e.getEntity();UUID id=p.getUniqueId();Match m=matches.get(id);
        if(m==null)return;
        e.getDrops().clear();e.setDroppedExp(0);e.setDeathMessage(null);
        UUID killer=lastHit.get(id);
        if(killer==null&&p.getKiller()!=null)killer=p.getKiller().getUniqueId();
        if(killer!=null&&killer.equals(m.opponent(id)))players.set(killer+".stats.kills",players.getInt(killer+".stats.kills")+1);
        players.set(id+".stats.deaths",players.getInt(id+".stats.deaths")+1);savePlayers();
        m.eliminated.add(id);
        Bukkit.getScheduler().runTaskLater(this,()->{
            List<UUID> eliminatedTeam=m.teamA.contains(id)?m.teamA:m.teamB;
            boolean wiped=eliminatedTeam.stream().allMatch(m.eliminated::contains);
            if(wiped){UUID winner=m.teamA.contains(id)?m.teamB.get(0):m.teamA.get(0);finishMatch(m,winner,"Team eliminated.");}
        },2L);
    }
    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Player p=e.getPlayer();Match m=matches.get(p.getUniqueId());
        if(m!=null){Location loc=matchLocation(m,m.teamA.contains(p.getUniqueId())?"spawn1":"spawn2");if(loc!=null)e.setRespawnLocation(loc);}
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Player p=e.getPlayer();UUID id=p.getUniqueId();Match m=matches.get(id);
        if(m!=null) {
            if(!m.isTeam())finishMatch(m,m.opponent(id),"Opponent disconnected.");
            else {m.eliminated.add(id);List<UUID> team=m.teamA.contains(id)?m.teamA:m.teamB;
                if(team.stream().allMatch(m.eliminated::contains))finishMatch(m,m.teamA.contains(id)?m.teamB.get(0):m.teamA.get(0),"Team disconnected.");}
        }
        for(Deque<UUID> q:queues.values())q.remove(id);
        challenges.remove(id);challenges.entrySet().removeIf(x->x.getValue().from().equals(id));
        eventPlayers.remove(id);spectators.remove(id);
        if(active.containsKey(id))restore(p,true);
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p=e.getPlayer();players.set(p.getUniqueId()+".last-name",p.getName());
        if(!p.hasPlayedBefore()) { Location first=location("settings.selector-spawn"); if(first!=null)p.teleport(first); Material sm=Material.matchMaterial(getConfig().getString("settings.selector-item.material","NETHER_STAR"));if(sm==null)sm=Material.NETHER_STAR;p.getInventory().setItem(Math.max(0,Math.min(8,getConfig().getInt("settings.selector-item.slot",4))),item(sm,SELECTOR_NAME,"&7Right-click to open AdPVP modes")); }
        if(players.contains(p.getUniqueId()+".session.contents")) {
            Bukkit.getScheduler().runTaskLater(this,()->{if(p.isOnline())restore(p,true);},2L);
        }
        savePlayers();
    }
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if(getConfig().getBoolean("settings.protect-selector-inventory",true) && isSelector(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }
    @EventHandler public void onSwap(PlayerSwapHandItemsEvent e) {
        if(getConfig().getBoolean("settings.protect-selector-inventory",true) && (isSelector(e.getMainHandItem()) || isSelector(e.getOffHandItem()))) e.setCancelled(true);
    }
    private boolean isSelector(ItemStack it) {
        return it!=null && it.hasItemMeta() && SELECTOR_NAME.equals(it.getItemMeta().getDisplayName());
    }
    @EventHandler public void onCommandPreprocess(PlayerCommandPreprocessEvent e) {
        if(active.containsKey(e.getPlayer().getUniqueId())&&e.getMessage().toLowerCase(Locale.ROOT).startsWith("/enderchest"))e.setCancelled(true);
    }
    @EventHandler public void onOpen(InventoryOpenEvent e) {
        if(e.getPlayer() instanceof Player p&&active.containsKey(p.getUniqueId())&&e.getInventory().getType()==InventoryType.ENDER_CHEST)e.setCancelled(true);
    }
    @EventHandler public void onFood(FoodLevelChangeEvent e) {
        if(e.getEntity() instanceof Player p&&matches.containsKey(p.getUniqueId())&&matches.get(p.getUniqueId()).mode.equals("boxing"))e.setCancelled(true);
    }
}
