package com.aimvortex.adpvp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class AdPVP extends JavaPlugin implements Listener, CommandExecutor {
    private YamlConfiguration modes, players;
    private File modesFile, playersFile;
    private final Map<UUID,String> active = new HashMap<>();
    private final Map<UUID,String> editing = new HashMap<>();
    private final Set<UUID> restoring = new HashSet<>();
    private final List<String> modeIds = List.of("axe","sword","crystal","uhc","boxing","mace","spear");
    private static final String SELECTOR = "§6§lAdPVP §8| §fModes";
    private static final String MODE_GUI = "§0§lAdPVP §8» §6Modes";
    private static final String ADMIN_GUI = "§0§lAdPVP §8» §6Admin";

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResource("modes.yml", false);
        saveResource("messages.yml", false);
        modesFile = new File(getDataFolder(),"modes.yml");
        playersFile = new File(getDataFolder(),"players.yml");
        modes = YamlConfiguration.loadConfiguration(modesFile);
        players = YamlConfiguration.loadConfiguration(playersFile);
        Objects.requireNonNull(getCommand("adpvp")).setExecutor(this);
        Objects.requireNonNull(getCommand("advocate")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this,this);
        for (String key : players.getKeys(false)) {
            try {
                UUID id=UUID.fromString(key);
                String mode=players.getString(key+".active");
                if (mode!=null && modeIds.contains(mode)) active.put(id,mode);
            } catch (IllegalArgumentException ignored) {}
        }
        getLogger().info("AdPVP enabled with "+modeIds.size()+" modes.");
    }
    @Override public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) if (active.containsKey(p.getUniqueId())) leaveMode(p,true);
        savePlayers();
    }

    private String color(String s) { return ChatColor.translateAlternateColorCodes('&',s==null?"":s); }
    private void msg(CommandSender sender,String key) {
        String value=YamlConfiguration.loadConfiguration(new File(getDataFolder(),"messages.yml")).getString(key,"&cMissing message: "+key);
        sender.sendMessage(color("&6&lAdPVP &8» ")+color(value));
    }
    private Location parseLocation(String raw) {
        if(raw==null || raw.isBlank()) return null;
        String[] a=raw.split(",");
        if(a.length<6) return null;
        World w=Bukkit.getWorld(a[0]); if(w==null) return null;
        try { return new Location(w,Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]),Float.parseFloat(a[4]),Float.parseFloat(a[5])); }
        catch(NumberFormatException ex){return null;}
    }
    private Location readLocation(String path) { return parseLocation(getConfig().getString(path)); }
    private void writeLocation(String path,Location l) {
        getConfig().set(path,l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ()+","+l.getYaw()+","+l.getPitch());
        saveConfig();
    }
    private String modePath(String mode) { return "modes."+mode; }
    private String modeName(String mode) { return color(modes.getString(modePath(mode)+".display",mode)); }
    private ItemStack named(Material material,String name,String lore) {
        ItemStack item=new ItemStack(material); ItemMeta meta=item.getItemMeta();
        meta.setDisplayName(color(name));
        if(lore!=null) meta.setLore(Arrays.stream(lore.split("\\n")).map(this::color).toList());
        item.setItemMeta(meta); return item;
    }
    private void selectorItem(Player p) {
        Material mat=Material.matchMaterial(getConfig().getString("settings.selector-item.material","NETHER_STAR"));
        if(mat==null) mat=Material.NETHER_STAR;
        ItemStack item=named(mat,getConfig().getString("settings.selector-item.name","&6&lAdPVP &8| &fModes"),"&7Right-click to select a mode");
        int slot=Math.max(0,Math.min(8,getConfig().getInt("settings.selector-item.slot",4)));
        p.getInventory().setItem(slot,item);
    }
    private void openModes(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,MODE_GUI);
        fill(inv);
        int[] slots={10,11,12,13,14,15,16};
        for(int i=0;i<modeIds.size();i++){
            String id=modeIds.get(i); Material mat=Material.matchMaterial(modes.getString(modePath(id)+".icon","PAPER"));
            if(mat==null) mat=Material.PAPER;
            inv.setItem(slots[i],named(mat,modes.getString(modePath(id)+".display","&6"+id),modes.getString(modePath(id)+".description","&7Select mode")+"\n&fClick to join"));
        }
        inv.setItem(22,named(Material.BOOK,"&f&lYour Kit","&7Edit the kit for your active mode"));
        p.openInventory(inv);
    }
    private void openKitEditor(Player p,String mode) {
        String title="§0§lKit Editor §8» §6"+mode.toUpperCase(Locale.ROOT);
        Inventory inv=Bukkit.createInventory(null,54,title);
        String key=p.getUniqueId()+".kits."+mode;
        ItemStack[] contents=players.contains(key+".contents")?readItems(players.getList(key+".contents"),36):p.getInventory().getStorageContents();
        ItemStack[] armor=players.contains(key+".armor")?readItems(players.getList(key+".armor"),4):p.getInventory().getArmorContents();
        for(int i=0;i<36;i++) if(contents[i]!=null) inv.setItem(i,contents[i]);
        for(int i=0;i<4;i++) if(armor[i]!=null) inv.setItem(45+i,armor[i]);
        inv.setItem(49,named(Material.PAPER,"&fArmor slots","&7Slots 46-49 are helmet, chestplate, leggings, boots"));
        inv.setItem(53,named(Material.LIME_DYE,"&a&lSAVE KIT","&7Click to save your personal "+mode+" kit"));
        p.openInventory(inv);
    }
    private void saveKitFromEditor(Player p,Inventory inv,String mode) {
        ItemStack[] contents=new ItemStack[36];
        for(int i=0;i<36;i++) contents[i]=inv.getItem(i);
        ItemStack[] armor=new ItemStack[4];
        for(int i=0;i<4;i++) armor[i]=inv.getItem(45+i);
        String path=p.getUniqueId()+".kits."+mode;
        players.set(path+".contents",contents);
        players.set(path+".armor",armor);
        savePlayers();
        p.sendMessage(color("&6&lAdPVP &8» &a"+mode+" kit saved."));
    }
    private void openAdmin(Player p) {
        Inventory inv=Bukkit.createInventory(null,27,ADMIN_GUI); fill(inv);
        inv.setItem(11,named(Material.COMPASS,"&6Set Selector Spawn","&7Save your current location"));
        inv.setItem(13,named(Material.IRON_SWORD,"&6Mode Spawn 1","&7Choose a mode in chat after clicking"));
        inv.setItem(15,named(Material.SHIELD,"&6Mode Spawn 2","&7Choose a mode in chat after clicking"));
        p.openInventory(inv);
    }
    private void fill(Inventory inv) {
        Material mat=Material.matchMaterial(getConfig().getString("gui.filler","BLACK_STAINED_GLASS_PANE"));
        if(mat==null) mat=Material.BLACK_STAINED_GLASS_PANE;
        ItemStack pane=named(mat," ","");
        for(int i=0;i<inv.getSize();i++) inv.setItem(i,pane);
    }
    private void savePlayers(){ try{players.save(playersFile);}catch(IOException e){getLogger().severe("Could not save players.yml: "+e.getMessage());} }
    private void snapshot(Player p) {
        String base=p.getUniqueId().toString()+".survival.";
        players.set(base+"contents",p.getInventory().getStorageContents());
        players.set(base+"armor",p.getInventory().getArmorContents());
        players.set(base+"offhand",p.getInventory().getItemInOffHand());
        players.set(base+"ender",p.getEnderChest().getContents());
        players.set(base+"level",p.getLevel()); players.set(base+"exp",p.getExp());
        players.set(base+"totalExp",p.getTotalExperience()); players.set(base+"gamemode",p.getGameMode().name());
        Location at=p.getLocation();
        players.set(base+"location",at.getWorld().getName()+","+at.getX()+","+at.getY()+","+at.getZ()+","+at.getYaw()+","+at.getPitch());
        savePlayers();
    }
    private void restore(Player p) {
        String base=p.getUniqueId().toString()+".survival.";
        if(!players.contains(base+"contents")) return;
        Location returnLocation=parseLocation(players.getString(base+"location"));
        restoring.add(p.getUniqueId());
        p.getInventory().clear();
        p.getInventory().setStorageContents(readItems(players.getList(base+"contents"),36));
        p.getInventory().setArmorContents(readItems(players.getList(base+"armor"),4));
        p.getInventory().setItemInOffHand((ItemStack)players.get(base+"offhand"));
        p.getEnderChest().setContents(readItems(players.getList(base+"ender"),27));
        p.setLevel(players.getInt(base+"level")); p.setExp((float)players.getDouble(base+"exp"));
        p.setTotalExperience(players.getInt(base+"totalExp"));
        try{p.setGameMode(GameMode.valueOf(players.getString(base+"gamemode","SURVIVAL")));}catch(Exception ignored){}
        players.set(base,null); players.set(p.getUniqueId()+".active",null); active.remove(p.getUniqueId());
        savePlayers();
        if(returnLocation!=null) p.teleport(returnLocation);
        Bukkit.getScheduler().runTaskLater(this,()->restoring.remove(p.getUniqueId()),1L);
    }
    private ItemStack[] readItems(List<?> list,int size) {
        ItemStack[] out=new ItemStack[size]; if(list==null)return out;
        for(int i=0;i<Math.min(size,list.size());i++) if(list.get(i) instanceof ItemStack item) out[i]=item;
        return out;
    }
    private void applyKit(Player p,String mode) {
        String path=p.getUniqueId()+".kits."+mode;
        if(players.contains(path+".contents")) {
            p.getInventory().setStorageContents(readItems(players.getList(path+".contents"),36));
            p.getInventory().setArmorContents(readItems(players.getList(path+".armor"),4));
            return;
        }
        p.getInventory().clear(); p.getInventory().setArmorContents(new ItemStack[4]);
        p.sendMessage(color("&eNo saved kit for this mode yet. Set up your inventory, then use /adpvp kit save."));
    }
    private void joinMode(Player p,String mode) {
        if(!modeIds.contains(mode)){msg(p,"mode-missing");return;}
        if(!active.containsKey(p.getUniqueId())) snapshot(p);
        active.put(p.getUniqueId(),mode); players.set(p.getUniqueId()+".active",mode); savePlayers();
        p.getInventory().clear();
        p.getEnderChest().clear();
        p.setLevel(0); p.setExp(0.0f); p.setTotalExperience(0);
        applyKit(p,mode);
        Location spawn=readLocation(modePath(mode)+".spawn1");
        if(spawn==null) spawn=readLocation("settings.selector-spawn");
        if(spawn!=null)p.teleport(spawn);
        p.sendMessage(color("&6&lAdPVP &8» &aJoined "+modeName(mode)));
    }
    private void leaveMode(Player p,boolean quiet) {
        if(!active.containsKey(p.getUniqueId()))return;
        restore(p);
        if(!quiet)p.sendMessage(color("&6&lAdPVP &8» &aReturned to Survival."));
    }
    private void saveKit(Player p,String mode) {
        if(mode==null)return;
        String path=p.getUniqueId()+".kits."+mode;
        players.set(path+".contents",p.getInventory().getStorageContents());
        players.set(path+".armor",p.getInventory().getArmorContents());
        savePlayers(); p.sendMessage(color("&6&lAdPVP &8» &a"+mode+" kit saved."));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if(command.getName().equalsIgnoreCase("advocate")) {
            if(!(sender instanceof Player p)){msg(sender,"player-only");return true;}
            if(!p.hasPermission("adpvp.admin")){msg(p,"no-permission");return true;}
            if(args.length==1&&args[0].equalsIgnoreCase("setspawn")){writeLocation("settings.selector-spawn",p.getLocation());msg(p,"main-spawn-set");}
            else p.sendMessage(color("&cUsage: /advocate setspawn"));
            return true;
        }
        if(args.length==0||args[0].equalsIgnoreCase("gui")) {
            if(sender instanceof Player p)openModes(p);else msg(sender,"player-only"); return true;
        }
        if(args[0].equalsIgnoreCase("admin")) {
            if(!(sender instanceof Player p)){msg(sender,"player-only");return true;}
            if(!p.hasPermission("adpvp.admin")){msg(p,"no-permission");return true;} openAdmin(p);return true;
        }
        if(args[0].equalsIgnoreCase("leave")) {
            if(sender instanceof Player p)leaveMode(p,false);else msg(sender,"player-only");return true;
        }
        if(args[0].equalsIgnoreCase("kit")) {
            if(!(sender instanceof Player p)){msg(sender,"player-only");return true;}
            String mode=active.get(p.getUniqueId());
            if(mode==null){p.sendMessage(color("&cJoin a mode first."));return true;}
            if(args.length>1&&args[1].equalsIgnoreCase("save"))saveKit(p,mode);
            else if(args.length>1&&args[1].equalsIgnoreCase("reset")){players.set(p.getUniqueId()+".kits."+mode,null);savePlayers();applyKit(p,mode);}
            else openKitEditor(p,mode);
            return true;
        }
        if(args.length==2&&(args[1].equalsIgnoreCase("setspawn1")||args[1].equalsIgnoreCase("setspawn2"))) {
            if(!(sender instanceof Player p)){msg(sender,"player-only");return true;}
            if(!p.hasPermission("adpvp.admin")){msg(p,"no-permission");return true;}
            String mode=args[0].toLowerCase(Locale.ROOT); if(!modeIds.contains(mode)){msg(p,"mode-missing");return true;}
            String which=args[1].toLowerCase(Locale.ROOT).endsWith("1")?"spawn1":"spawn2";
            writeLocation(modePath(mode)+"."+which,p.getLocation());
            p.sendMessage(color("&6&lAdPVP &8» &aSaved "+which+" for "+mode+"."));
            return true;
        }
        p.sendMessage(color("&cUsage: /adpvp gui, /adpvp admin, /adpvp leave, /adpvp kit [save|reset]"));
        return true;
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if(!(e.getWhoClicked() instanceof Player p))return;
        String title=e.getView().getTitle();
        if(title.startsWith("§0§lKit Editor §8» §6")) {
            if(e.getRawSlot()<0 || e.getRawSlot()>=54) { e.setCancelled(true); return; }
            if(e.getRawSlot()==49 || e.getRawSlot()==50 || e.getRawSlot()==51 || e.getRawSlot()==52) { e.setCancelled(true); return; }
            if(e.getRawSlot()==53) {
                e.setCancelled(true);
                String mode=title.substring("§0§lKit Editor §8» §6".length()).toLowerCase(Locale.ROOT);
                saveKitFromEditor(p,e.getInventory(),mode);
                p.closeInventory();
                return;
            }
            if(e.getRawSlot()>=36 && e.getRawSlot()<=44) e.setCancelled(true);
            return;
        }
        if(title.equals(MODE_GUI)||title.equals(ADMIN_GUI)){e.setCancelled(true);if(e.getCurrentItem()==null)return;
            if(title.equals(MODE_GUI)){
                int slot=e.getRawSlot(); String[] ids={"axe","sword","crystal","uhc","boxing","mace","spear"};
                int[] slots={10,11,12,13,14,15,16};
                for(int i=0;i<slots.length;i++)if(slot==slots[i]){p.closeInventory();joinMode(p,ids[i]);return;}
                if(slot==22){String mode=active.get(p.getUniqueId());if(mode==null)p.sendMessage(color("&cJoin a mode first."));else{p.closeInventory();openKitEditor(p,mode);}}
            } else if(p.hasPermission("adpvp.admin")) {
                if(e.getRawSlot()==11){writeLocation("settings.selector-spawn",p.getLocation());p.sendMessage(color("&aSelector spawn saved."));}
                else if(e.getRawSlot()==13||e.getRawSlot()==15){p.closeInventory();p.sendMessage(color("&eRun /adpvp <mode> setspawn"+(e.getRawSlot()==13?"1":"2")+" to save this location."));}
            }
        }
    }
    @EventHandler public void onInteract(PlayerInteractEvent e) {
        if(e.getItem()==null||!e.getItem().hasItemMeta())return;
        if(SELECTOR.equals(e.getItem().getItemMeta().getDisplayName())||color(getConfig().getString("settings.selector-item.name","&6&lAdPVP &8| &fModes")).equals(e.getItem().getItemMeta().getDisplayName())) {
            e.setCancelled(true);openModes(e.getPlayer());
        }
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p=e.getEntity(); if(!active.containsKey(p.getUniqueId()))return;
        e.getDrops().clear(); e.setDroppedExp(0);
    }
    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Player p=e.getPlayer(); String mode=active.get(p.getUniqueId()); if(mode==null)return;
        Location loc=readLocation(modePath(mode)+".spawn1");
        if(loc!=null)e.setRespawnLocation(loc);
        Bukkit.getScheduler().runTaskLater(this,()->{p.getInventory().clear();selectorItem(p);p.sendMessage(color("&6&lAdPVP &8» &eUse your selector to rejoin "+modeName(mode)+"."));},1L);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Player p=e.getPlayer(); if(active.containsKey(p.getUniqueId())&&getConfig().getBoolean("settings.restore-survival-on-quit",true))leaveMode(p,true);
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        if(active.containsKey(p.getUniqueId())) { active.remove(p.getUniqueId()); restore(p); }
    }
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if(active.containsKey(e.getPlayer().getUniqueId())&&e.getItemDrop().getItemStack().getType()==Material.NETHER_STAR)e.setCancelled(true);
    }
    @EventHandler public void onClose(InventoryCloseEvent e) { }
}