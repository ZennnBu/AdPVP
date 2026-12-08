package com.aimvortex.adpvp;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;

public final class AdvancedSystems implements Listener {
    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<UUID,UUID> partyInvites = new HashMap<>();
    private final Map<UUID,LinkedHashSet<UUID>> parties = new HashMap<>();
    private final Map<UUID,Integer> streaks = new HashMap<>();
    private final Map<UUID,Long> onlineSince = new HashMap<>();
    private BukkitTask playtimeTask;

    public AdvancedSystems(JavaPlugin plugin) {
        this.plugin=plugin;
        file=new File(plugin.getDataFolder(),"advanced.yml");
        data=YamlConfiguration.loadConfiguration(file);
        refreshSeason();
        for(Player p:Bukkit.getOnlinePlayers()) onlineSince.put(p.getUniqueId(),System.currentTimeMillis());
        playtimeTask=plugin.getServer().getScheduler().runTaskTimer(plugin, this::savePlaytime, 1200L, 1200L);
    }
    public void shutdown() { savePlaytime(); if(playtimeTask!=null)playtimeTask.cancel(); save(); }
    private void save() { try { data.save(file); } catch(IOException ex) { plugin.getLogger().severe("Could not save advanced.yml: "+ex.getMessage()); } }
    private String path(UUID id) { return "players."+id; }
    private void msg(CommandSender s,String m) { s.sendMessage("§6§lAdPVP §8» §r"+m); }
    private void refreshSeason() {
        String today=LocalDate.now().toString();
        String start=data.getString("season.start");
        if(start==null) { data.set("season.start",today); data.set("season.name","Season 1"); save(); return; }
        try {
            if(LocalDate.parse(start).plusDays(30).isBefore(LocalDate.now())) {
                int n=data.getInt("season.number",1)+1;
                data.set("season.number",n); data.set("season.name","Season "+n);
                data.set("season.start",today); data.set("season.archive."+n+".ended",today);
                for(String key:data.getConfigurationSection("players")==null?Collections.<String>emptySet():data.getConfigurationSection("players").getKeys(false))
                    data.set("players."+key+".seasonElo",1000);
                save();
            }
        } catch(Exception ex) { data.set("season.start",today); save(); }
    }
    private int elo(UUID id) { return data.getInt(path(id)+".seasonElo",1000); }
    private String division(int e) {
        if(e>=2000)return "§6Champion";
        if(e>=1750)return "§dMaster";
        if(e>=1500)return "§bDiamond";
        if(e>=1250)return "§eGold";
        if(e>=1100)return "§fSilver";
        return "§7Bronze";
    }
    private void changeElo(Player winner,Player loser) {
        int w=Math.max(0,elo(winner.getUniqueId())+25), l=Math.max(0,elo(loser.getUniqueId())-20);
        data.set(path(winner.getUniqueId())+".seasonElo",w);
        data.set(path(loser.getUniqueId())+".seasonElo",l);
        data.set(path(winner.getUniqueId())+".seasonWins",data.getInt(path(winner.getUniqueId())+".seasonWins")+1);
        data.set(path(loser.getUniqueId())+".seasonLosses",data.getInt(path(loser.getUniqueId())+".seasonLosses")+1);
        record(winner,"WIN vs "+loser.getName()+" (+25 ELO)");
        record(loser,"LOSS vs "+winner.getName()+" (-20 ELO)");
        save();
        msg(winner,"§a+25 ELO §8| "+division(w)+" §7("+w+")");
        msg(loser,"§c-20 ELO §8| "+division(l)+" §7("+l+")");
    }
    private void record(Player p,String result) {
        String k=path(p.getUniqueId())+".history";
        List<String> h=data.getStringList(k); h.add(0,LocalDate.now()+" | "+result);
        if(h.size()>10)h=h.subList(0,10); data.set(k,h);
    }
    private void savePlaytime() {
        long now=System.currentTimeMillis();
        for(Player p:Bukkit.getOnlinePlayers()) {
            UUID id=p.getUniqueId(); long last=onlineSince.getOrDefault(id,now);
            long minutes=Math.max(0,(now-last)/60000L);
            if(minutes>0) {
                String k=path(id);
                data.set(k+".minutes",data.getInt(k+".minutes")+minutes);
                data.set(k+".dailyMinutes",data.getInt(k+".dailyMinutes")+minutes);
                onlineSince.put(id,last+minutes*60000L);
                checkMissions(p);
            }
        }
        save();
    }
    private void checkMissions(Player p) {
        String k=path(p.getUniqueId());
        int kills=data.getInt(k+".dailyKills"), mins=data.getInt(k+".dailyMinutes");
        if(kills>=5&&!data.getBoolean(k+".claimed.kill5")) {
            data.set(k+".claimed.kill5",true);data.set(k+".points",data.getInt(k+".points")+50);
            msg(p,"§aDaily mission complete: 5 eliminations! §6+50 points");
        }
        if(mins>=30&&!data.getBoolean(k+".claimed.play30")) {
            data.set(k+".claimed.play30",true);data.set(k+".points",data.getInt(k+".points")+30);
            msg(p,"§aDaily mission complete: 30 minutes online! §6+30 points");
        }
    }
    private void dailyReset(Player p) {
        String k=path(p.getUniqueId()), today=LocalDate.now().toString();
        if(!today.equals(data.getString(k+".dailyDate"))) {
            data.set(k+".dailyDate",today);data.set(k+".dailyKills",0);data.set(k+".dailyMinutes",0);
            data.set(k+".claimed",null);
        }
    }
    private ItemStack icon(Material m,String title,String... lore) {
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();
        meta.setDisplayName(title);meta.setLore(Arrays.asList(lore));it.setItemMeta(meta);return it;
    }
    private void openProfile(Player p) {
        UUID id=p.getUniqueId();String k=path(id);
        Inventory inv=Bukkit.createInventory(null,27,"§0§lAdPVP §8» §6Profile");
        ItemStack pane=icon(Material.BLACK_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,pane);
        inv.setItem(10,icon(Material.GOLD_INGOT,"§6§lRank & ELO","§7"+division(elo(id)),"§fELO: §6"+elo(id),"§fSeason: §e"+data.getString("season.name","Season 1")));
        inv.setItem(13,icon(Material.DIAMOND_SWORD,"§f§lSeason Record","§aWins: "+data.getInt(k+".seasonWins"),"§cLosses: "+data.getInt(k+".seasonLosses")));
        inv.setItem(16,icon(Material.EMERALD,"§a§lReward Points","§fPoints: §6"+data.getInt(k+".points")));
        inv.setItem(22,icon(Material.PAPER,"§f§lRecent Matches","§7Use /adpvp advanced history"));
        p.openInventory(inv);
    }
    private void showHistory(Player p) {
        List<String> h=data.getStringList(path(p.getUniqueId())+".history");
        msg(p,"§6§lRECENT MATCH HISTORY");
        if(h.isEmpty()){msg(p,"§7No recorded ranked results yet.");return;}
        for(String line:h)msg(p,"§f"+line);
    }
    private UUID partyOwner(UUID member) {
        for(var entry:parties.entrySet()) if(entry.getValue().contains(member)) return entry.getKey();
        return null;
    }
    private void partyInfo(Player p) {
        UUID owner=partyOwner(p.getUniqueId());
        LinkedHashSet<UUID> group=owner==null?null:parties.get(owner);
        if(group==null) { msg(p,"§7You are not in a party. Use /adpvp advanced party create.");return; }
        String names=String.join("§7, §f",group.stream().map(id->{Player x=Bukkit.getPlayer(id);return x==null?"Offline":x.getName();}).toList());
        msg(p,"§6Party §8("+group.size()+"/5)§7: §f"+names);
    }
    private void invite(Player leader,Player target) {
        UUID owner=partyOwner(leader.getUniqueId());
        if(owner!=null&&!owner.equals(leader.getUniqueId())) { msg(leader,"§cOnly the party leader can invite players.");return; }
        LinkedHashSet<UUID> group=parties.get(leader.getUniqueId());
        if(group==null){group=new LinkedHashSet<>();group.add(leader.getUniqueId());parties.put(leader.getUniqueId(),group);}
        if(group.size()>=5){msg(leader,"§cParty is full (5 players).");return;}
        partyInvites.put(target.getUniqueId(),leader.getUniqueId());
        msg(leader,"§aParty invite sent to "+target.getName()+".");
        msg(target,"§e"+leader.getName()+" invited you. Use /adpvp advanced party accept.");
    }
    private void acceptInvite(Player p) {
        UUID leader=partyInvites.remove(p.getUniqueId());
        if(leader==null||Bukkit.getPlayer(leader)==null){msg(p,"§cNo valid party invite.");return;}
        LinkedHashSet<UUID> group=parties.get(leader);
        if(group==null||group.size()>=5){msg(p,"§cThat party is no longer available.");return;}
        for(LinkedHashSet<UUID> g:parties.values())g.remove(p.getUniqueId());
        group.add(p.getUniqueId());
        for(UUID id:group){Player member=Bukkit.getPlayer(id);if(member!=null)msg(member,"§e"+p.getName()+" joined the party.");}
    }
    private void leaveParty(Player p) {
        UUID id=p.getUniqueId();UUID owner=null;
        for(var entry:parties.entrySet())if(entry.getValue().contains(id)){owner=entry.getKey();break;}
        if(owner==null){msg(p,"§cYou are not in a party.");return;}
        LinkedHashSet<UUID> group=parties.get(owner);
        if(owner.equals(id)) {
            parties.remove(owner);
            for(UUID member:group){Player online=Bukkit.getPlayer(member);if(online!=null)msg(online,"§cParty disbanded.");}
        } else {group.remove(id);msg(p,"§eYou left the party.");}
    }
    public boolean handle(CommandSender sender,String[] args) {
        if(args.length<2){msg(sender,"§eAdvanced: profile, season, history, missions, party, cosmetic, top");return true;}
        String sub=args[1].toLowerCase(Locale.ROOT);
        if(!(sender instanceof Player p)) {msg(sender,"§cIn-game only.");return true;}
        dailyReset(p);
        switch(sub) {
            case "season" -> msg(p,"§6"+data.getString("season.name","Season 1")+" §8| §fStarted: §e"+data.getString("season.start","unknown")+" §8| §fResets every 30 days.");
            case "profile" -> openProfile(p);
            case "history" -> showHistory(p);
            case "missions" -> {String k=path(p.getUniqueId());msg(p,"§6§lDAILY MISSIONS");msg(p,"§f5 eliminations: §e"+data.getInt(k+".dailyKills")+"/5 §8(§6+50 points§8)");msg(p,"§f30 minutes online: §e"+data.getInt(k+".dailyMinutes")+"/30 §8(§6+30 points§8)");msg(p,"§fReward points: §6"+data.getInt(k+".points"));checkMissions(p);}
            case "party" -> {
                if(args.length==3&&args[2].equalsIgnoreCase("create")){leaveParty(p);LinkedHashSet<UUID> g=new LinkedHashSet<>();g.add(p.getUniqueId());parties.put(p.getUniqueId(),g);msg(p,"§aParty created.");}
                else if(args.length==4&&args[2].equalsIgnoreCase("invite")){Player t=Bukkit.getPlayerExact(args[3]);if(t==null||t.equals(p))msg(p,"§cPlayer not found.");else invite(p,t);}
                else if(args.length==3&&args[2].equalsIgnoreCase("accept"))acceptInvite(p);
                else if(args.length==3&&args[2].equalsIgnoreCase("leave"))leaveParty(p);
                else partyInfo(p);
            }
            case "cosmetic" -> {
                if(args.length<3){msg(p,"§eCosmetics: none, flame, happy, endrod. Use /adpvp advanced cosmetic <type>");return true;}
                String type=args[2].toLowerCase(Locale.ROOT);
                if(!Set.of("none","flame","happy","endrod").contains(type)){msg(p,"§cUnknown cosmetic.");return true;}
                data.set(path(p.getUniqueId())+".cosmetic",type);save();msg(p,"§aKill effect set to §6"+type+".");
            }
            case "top" -> {
                List<String> ids=data.getConfigurationSection("players")==null?new ArrayList<>():new ArrayList<>(data.getConfigurationSection("players").getKeys(false));
                ids.sort((a,b)->Integer.compare(data.getInt("players."+b+".seasonElo",1000),data.getInt("players."+a+".seasonElo",1000)));
                msg(p,"§6§lSEASON LEADERBOARD");
                for(int i=0;i<Math.min(10,ids.size());i++){String id=ids.get(i);OfflinePlayer op=Bukkit.getOfflinePlayer(UUID.fromString(id));msg(p,"§e#"+(i+1)+" §f"+(op.getName()==null?"Unknown":op.getName())+" §8- §6"+data.getInt("players."+id+".seasonElo",1000));}
            }
            default -> msg(p,"§eAdvanced: profile, season, history, missions, party, cosmetic, top");
        }
        save();return true;
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {onlineSince.put(e.getPlayer().getUniqueId(),System.currentTimeMillis());dailyReset(e.getPlayer());}
    @EventHandler public void onQuit(PlayerQuitEvent e) {savePlaytime();onlineSince.remove(e.getPlayer().getUniqueId());leavePartyQuiet(e.getPlayer().getUniqueId());}
    private void leavePartyQuiet(UUID id) {
        UUID owner=null;for(var x:parties.entrySet())if(x.getValue().contains(id)){owner=x.getKey();break;}
        if(owner!=null){LinkedHashSet<UUID> g=parties.get(owner);if(owner.equals(id))parties.remove(owner);else g.remove(id);}
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player victim=e.getEntity(), killer=victim.getKiller();
        streaks.remove(victim.getUniqueId());
        if(killer==null||killer.equals(victim))return;
        dailyReset(killer);String k=path(killer.getUniqueId());
        data.set(k+".dailyKills",data.getInt(k+".dailyKills")+1);
        int streak=streaks.merge(killer.getUniqueId(),1,Integer::sum);
        data.set(k+".totalKills",data.getInt(k+".totalKills")+1);
        String effect=data.getString(k+".cosmetic","none");
        Location at=victim.getLocation().add(0,1,0);
        switch(effect) {
            case "flame" -> victim.getWorld().spawnParticle(Particle.FLAME,at,28,.35,.45,.35,.02);
            case "happy" -> victim.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,at,24,.4,.5,.4,.1);
            case "endrod" -> victim.getWorld().spawnParticle(Particle.END_ROD,at,22,.35,.45,.35,.04);
        }
        if(streak==3||streak==5||streak==10)Bukkit.broadcastMessage("§6§lAdPVP §8» §e"+killer.getName()+" is on a "+streak+" kill streak!");
        checkMissions(killer);
        if(data.getBoolean("settings.seasonalElo",true) && plugin instanceof AdPVP core && core.isInMatch(killer.getUniqueId()) && core.isInMatch(victim.getUniqueId())) changeElo(killer,victim);
        save();
    }
}
