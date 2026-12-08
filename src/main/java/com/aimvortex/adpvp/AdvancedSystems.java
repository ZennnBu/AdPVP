package com.aimvortex.adpvp;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class AdvancedSystems implements Listener {
    private final JavaPlugin plugin;
    private final File file;
    private final File playersFile;
    private final YamlConfiguration data;
    private final Map<UUID,UUID> partyInvites = new HashMap<>();
    private final Map<String,List<List<UUID>>> teamQueues = new HashMap<>();
    private final Map<UUID,LinkedHashSet<UUID>> parties = new HashMap<>();
    private final Map<UUID,Integer> streaks = new HashMap<>();
    private final Map<UUID,Long> onlineSince = new HashMap<>();
    private final Map<UUID,UUID> comboTargets = new HashMap<>();
    private final Map<UUID,Integer> combos = new HashMap<>();
    private final Map<UUID,Long> lastComboAt = new HashMap<>();
    private BukkitTask playtimeTask;
    private final Map<UUID,List<String>> replayFrames = new HashMap<>();
    private final Map<UUID,Long> replayLastSample = new HashMap<>();
    private final Map<UUID,Set<String>> replayIds = new HashMap<>();
    private BukkitTask replayTask;

    public AdvancedSystems(JavaPlugin plugin) {
        this.plugin=plugin;
        file=new File(plugin.getDataFolder(),"advanced.yml");
        playersFile=new File(plugin.getDataFolder(),"players.yml");
        data=YamlConfiguration.loadConfiguration(file);
        loadParties();
        refreshSeason();
        for(Player p:Bukkit.getOnlinePlayers()) onlineSince.put(p.getUniqueId(),System.currentTimeMillis());
        playtimeTask=plugin.getServer().getScheduler().runTaskTimer(plugin, this::savePlaytime, 1200L, 1200L);
        replayTask=plugin.getServer().getScheduler().runTaskTimer(plugin,this::flushFinishedReplays,20L,20L);
    }
    public void shutdown() { savePlaytime(); saveParties(); flushAllReplays(); if(playtimeTask!=null)playtimeTask.cancel(); if(replayTask!=null)replayTask.cancel(); save(); }
    private void save() { try { data.save(file); } catch(IOException ex) { plugin.getLogger().severe("Could not save advanced.yml: "+ex.getMessage()); } }
    private String path(UUID id) { return "players."+id; }
    private void msg(CommandSender s,String m) { s.sendMessage("§6§lAdPVP §8» §r"+m); }

    private void loadParties() {
        var section=data.getConfigurationSection("parties");
        if(section==null)return;
        for(String ownerKey:section.getKeys(false)) {
            try {
                UUID owner=UUID.fromString(ownerKey);
                LinkedHashSet<UUID> members=new LinkedHashSet<>();
                for(String raw:data.getStringList("parties."+ownerKey)) {
                    try { members.add(UUID.fromString(raw)); } catch(IllegalArgumentException ignored) {}
                }
                members.add(owner);
                if(members.size()>5) {
                    LinkedHashSet<UUID> limited=new LinkedHashSet<>();
                    limited.add(owner);
                    for(UUID member:members)if(!member.equals(owner)&&limited.size()<5)limited.add(member);
                    members=limited;
                }
                parties.put(owner,members);
            } catch(IllegalArgumentException ignored) {}
        }
    }
    private void saveParties() {
        data.set("parties",null);
        for(var entry:parties.entrySet())
            data.set("parties."+entry.getKey(),entry.getValue().stream().map(UUID::toString).toList());
        save();
    }
    private void refreshSeason() {
        String today=LocalDate.now().toString();
        String start=data.getString("season.start");
        if(start==null) { data.set("season.start",today); data.set("season.number",1); data.set("season.name","Season 1"); save(); return; }
        try {
            LocalDate started=LocalDate.parse(start);
            if(!started.plusDays(30).isAfter(LocalDate.now())) {
                int n=data.getInt("season.number",1)+1;
                data.set("season.archive."+data.getInt("season.number",1)+".ended",today);
                data.set("season.number",n); data.set("season.name","Season "+n);
                data.set("season.start",today);
                var section=data.getConfigurationSection("players");
                if(section!=null)for(String key:section.getKeys(false)) {
                    data.set("players."+key+".seasonElo",1000);
                    data.set("players."+key+".seasonWins",0);
                    data.set("players."+key+".seasonLosses",0);
                }
                save();
            }
        } catch(Exception ex) { data.set("season.start",today); save(); }
    }
    private String encode(Location l) {
        if(l==null||l.getWorld()==null)return null;
        return l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ()+","+l.getYaw()+","+l.getPitch();
    }
    @EventHandler public void captureReplay(PlayerMoveEvent e) {
        if(!(plugin instanceof AdPVP core)||!core.isInMatch(e.getPlayer().getUniqueId()))return;
        UUID id=e.getPlayer().getUniqueId();long now=System.currentTimeMillis();
        if(now-replayLastSample.getOrDefault(id,0L)<1000L)return;
        String frame=encode(e.getTo());if(frame==null)return;
        List<String> frames=replayFrames.computeIfAbsent(id,k->new ArrayList<>());
        if(frames.size()<360)frames.add(frame);
        replayLastSample.put(id,now);
    }
    private void flushFinishedReplays() {
        if(!(plugin instanceof AdPVP core))return;
        for(UUID id:new ArrayList<>(replayFrames.keySet()))if(!core.isInMatch(id))persistReplay(id);
    }
    private void flushAllReplays() { for(UUID id:new ArrayList<>(replayFrames.keySet()))persistReplay(id); }
    private void persistReplay(UUID id) {
        List<String> frames=replayFrames.remove(id);replayLastSample.remove(id);
        if(frames==null||frames.size()<2)return;
        String replayId=id.toString().substring(0,8)+"-"+System.currentTimeMillis();
        String base="replays."+replayId;
        data.set(base+".owner",id.toString());data.set(base+".created",System.currentTimeMillis());data.set(base+".frames",new ArrayList<>(frames));
        List<String> ids=data.getStringList("replay-index."+id);ids.add(0,replayId);
        while(ids.size()>10){String old=ids.remove(ids.size()-1);data.set("replays."+old,null);}
        data.set("replay-index."+id,ids);save();
    }
    private void replayCommand(Player p,String[] args) {
        List<String> ids=data.getStringList("replay-index."+p.getUniqueId());
        if(args.length<3||args[2].equalsIgnoreCase("list")) {
            msg(p,"§6§lYOUR PLAYABLE REPLAYS");
            if(ids.isEmpty()){msg(p,"§7No completed replay captured yet.");return;}
            for(String id:ids)msg(p,"§e"+id+" §8| §f/adpvp advanced replay play "+id);
            return;
        }
        if(args[2].equalsIgnoreCase("play")&&args.length>=4) {
            String id=args[3];if(!ids.contains(id)){msg(p,"§cReplay not found in your replay library.");return;}
            List<String> frames=data.getStringList("replays."+id+".frames");
            if(plugin instanceof AdPVP core)core.playReplay(p,frames);
            return;
        }
        msg(p,"§eUse /adpvp advanced replay list|play <id>.");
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
        if(h.size()>10)h=new ArrayList<>(h.subList(0,10)); data.set(k,h);
    }
    private void savePlaytime() {
        long now=System.currentTimeMillis();
        for(Player p:Bukkit.getOnlinePlayers()) {
            dailyReset(p);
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
        if(plugin instanceof AdPVP core && !core.getConfig().getBoolean("settings.daily-missions",true))return;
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
        inv.setItem(22,icon(Material.PAPER,"§f§lMatch Records","§7Use /adpvp advanced replay"));
        p.openInventory(inv);
    }
    private void showHistory(Player p) {
        List<String> h=data.getStringList(path(p.getUniqueId())+".history");
        msg(p,"§6§lRECENT RANKED HISTORY");
        if(h.isEmpty()){msg(p,"§7No recorded ranked results yet.");return;}
        for(String line:h)msg(p,"§f"+line);
    }
    private void showMatchRecords(Player p) {
        List<String> logs=data.getStringList(path(p.getUniqueId())+".matchRecords");
        msg(p,"§6§lRECENT MATCH RECORDS");
        if(logs.isEmpty()){msg(p,"§7No match records saved yet.");return;}
        for(String line:logs)msg(p,"§f"+line);
        msg(p,"§8These are match summaries, not playable video replays.");
    }
    private void saveMatchRecord(Player p,Player opponent,String mode,boolean won) {
        String k=path(p.getUniqueId());
        List<String> logs=data.getStringList(k+".matchRecords");
        String line=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))+
                " | "+mode+" | "+(won?"WIN":"LOSS")+" vs "+opponent.getName();
        logs.add(0,line);
        if(logs.size()>10)logs=new ArrayList<>(logs.subList(0,10));
        data.set(k+".matchRecords",logs);
        data.set(k+".rematch.player",opponent.getUniqueId().toString());
        data.set(k+".rematch.name",opponent.getName());
        data.set(k+".rematch.mode",mode);
        data.set(k+".rematch.savedAt",System.currentTimeMillis());
    }
    private void rematch(Player p) {
        String k=path(p.getUniqueId());
        String raw=data.getString(k+".rematch.player");
        String mode=data.getString(k+".rematch.mode");
        if(raw==null||mode==null){msg(p,"§cNo previous opponent is saved yet.");return;}
        Player opponent;
        try { opponent=Bukkit.getPlayer(UUID.fromString(raw)); }
        catch(IllegalArgumentException ex){msg(p,"§cSaved opponent data is invalid.");return;}
        if(opponent==null||!opponent.isOnline()){msg(p,"§cYour previous opponent is offline.");return;}
        if(opponent.equals(p)){msg(p,"§cInvalid rematch opponent.");return;}
        p.performCommand("adpvp duel "+opponent.getName()+" "+mode);
        msg(opponent,"§e"+p.getName()+" requested a rematch in "+mode+". Use §f/adpvp accept§e.");
    }
    private void queueParty(Player leader,String mode) {
        if(!(plugin instanceof AdPVP core)){msg(leader,"§cMatch system unavailable.");return;}
        UUID owner=partyOwner(leader.getUniqueId());
        if(owner==null||!owner.equals(leader.getUniqueId())){msg(leader,"§cOnly a party leader can queue the party.");return;}
        if(!List.of("axe","sword","crystal","uhc","boxing","mace","spear").contains(mode)){msg(leader,"§cUnknown mode.");return;}
        List<UUID> team=new ArrayList<>(parties.getOrDefault(owner,new LinkedHashSet<>()));
        if(team.size()<2){msg(leader,"§cYou need at least 2 players in your party for team matchmaking.");return;}
        for(UUID id:team){Player member=Bukkit.getPlayer(id);if(member==null){msg(leader,"§cAll party members must be online.");return;}if(core.isInMatch(id)){msg(leader,"§cA party member is already in a match.");return;}}
        for(List<List<UUID>> q:teamQueues.values())q.removeIf(t->t.contains(owner));
        List<List<UUID>> q=teamQueues.computeIfAbsent(mode,k->new ArrayList<>());
        List<UUID> opponent=null;
        for(List<UUID> candidate:q)if(candidate.size()==team.size()){opponent=candidate;break;}
        if(opponent==null){q.add(team);for(UUID id:team){Player m=Bukkit.getPlayer(id);if(m!=null)msg(m,"§eParty queued for §6"+mode+" §7("+team.size()+"v"+team.size()+"). Waiting for another party...");}return;}
        q.remove(opponent);
        if(core.startTeamMatch(team,opponent,mode)) {
            for(UUID id:team){Player m=Bukkit.getPlayer(id);if(m!=null)msg(m,"§aTeam opponent found!");}
            for(UUID id:opponent){Player m=Bukkit.getPlayer(id);if(m!=null)msg(m,"§aTeam opponent found!");}
        } else {q.add(opponent);msg(leader,"§cCould not start team match. Check arena spawns and player availability.");}
    }
    private void unqueueParty(Player leader) {
        UUID owner=partyOwner(leader.getUniqueId());if(owner==null){msg(leader,"§cYou are not in a party.");return;}
        boolean removed=false;for(List<List<UUID>> q:teamQueues.values())removed|=q.removeIf(t->t.contains(owner));
        msg(leader,removed?"§eParty removed from team queue.":"§7Your party was not queued.");
    }
    private UUID partyOwner(UUID member) {
        for(var entry:parties.entrySet()) if(entry.getValue().contains(member)) return entry.getKey();
        return null;
    }
    private void partyInfo(Player p) {
        UUID owner=partyOwner(p.getUniqueId());
        LinkedHashSet<UUID> group=owner==null?null:parties.get(owner);
        if(group==null) { msg(p,"§7You are not in a party. Use /adpvp advanced party create.");return; }
        String names=String.join("§7, §f",group.stream().map(id->{Player x=Bukkit.getPlayer(id);return x==null?Bukkit.getOfflinePlayer(id).getName()==null?"Offline":Bukkit.getOfflinePlayer(id).getName():x.getName();}).toList());
        msg(p,"§6Party §8("+group.size()+"/5)§7: §f"+names);
        msg(p,"§7Leader: §f"+Bukkit.getOfflinePlayer(owner).getName());
    }
    private void invite(Player leader,Player target) {
        UUID owner=partyOwner(leader.getUniqueId());
        if(owner!=null&&!owner.equals(leader.getUniqueId())) { msg(leader,"§cOnly the party leader can invite players.");return; }
        LinkedHashSet<UUID> group=parties.get(leader.getUniqueId());
        if(group==null){group=new LinkedHashSet<>();group.add(leader.getUniqueId());parties.put(leader.getUniqueId(),group);}
        if(group.size()>=5){msg(leader,"§cParty is full (5 players).");return;}
        if(partyOwner(target.getUniqueId())!=null){msg(leader,"§cThat player is already in a party.");return;}
        partyInvites.put(target.getUniqueId(),leader.getUniqueId());
        msg(leader,"§aParty invite sent to "+target.getName()+".");
        msg(target,"§e"+leader.getName()+" invited you. Use /adpvp advanced party accept.");
        saveParties();
    }
    private void acceptInvite(Player p) {
        UUID leader=partyInvites.remove(p.getUniqueId());
        if(leader==null||Bukkit.getPlayer(leader)==null){msg(p,"§cNo valid party invite.");return;}
        LinkedHashSet<UUID> group=parties.get(leader);
        if(group==null||group.size()>=5){msg(p,"§cThat party is no longer available.");return;}
        UUID existing=partyOwner(p.getUniqueId());
        if(existing!=null){msg(p,"§cLeave your current party first.");return;}
        group.add(p.getUniqueId());
        for(UUID id:group){Player member=Bukkit.getPlayer(id);if(member!=null)msg(member,"§e"+p.getName()+" joined the party.");}
        saveParties();
    }
    private void leaveParty(Player p) {
        UUID id=p.getUniqueId();UUID owner=partyOwner(id);
        if(owner==null){msg(p,"§cYou are not in a party.");return;}
        for(List<List<UUID>> q:teamQueues.values())q.removeIf(t->t.contains(owner));
        LinkedHashSet<UUID> group=parties.get(owner);
        if(owner.equals(id)) {
            parties.remove(owner);
            for(UUID member:group){Player online=Bukkit.getPlayer(member);if(online!=null)msg(online,"§cParty disbanded.");}
        } else {group.remove(id);msg(p,"§eYou left the party.");}
        saveParties();
    }
    public boolean handle(CommandSender sender,String[] args) {
        if(args.length<2){msg(sender,"§eAdvanced: profile, season, history, replay, rematch, missions, party, shop, cosmetic, top");return true;}
        String sub=args[1].toLowerCase(Locale.ROOT);
        if(!(sender instanceof Player p)) {msg(sender,"§cIn-game only.");return true;}
        dailyReset(p);
        switch(sub) {
            case "season" -> msg(p,"§6"+data.getString("season.name","Season 1")+" §8| §fStarted: §e"+data.getString("season.start","unknown")+" §8| §fResets every 30 days.");
            case "profile" -> openProfile(p);
            case "history" -> showHistory(p);
            case "replay" -> replayCommand(p,args);
            case "rematch" -> rematch(p);
            case "missions" -> {String k=path(p.getUniqueId());msg(p,"§6§lDAILY MISSIONS");msg(p,"§f5 eliminations: §e"+data.getInt(k+".dailyKills")+"/5 §8(§6+50 points§8)");msg(p,"§f30 minutes online: §e"+data.getInt(k+".dailyMinutes")+"/30 §8(§6+30 points§8)");msg(p,"§fReward points: §6"+data.getInt(k+".points"));checkMissions(p);}
            case "party" -> {
                if(args.length==3&&args[2].equalsIgnoreCase("create")) {
                    UUID owner=partyOwner(p.getUniqueId());
                    if(owner!=null){msg(p,"§cLeave your current party first.");break;}
                    LinkedHashSet<UUID> g=new LinkedHashSet<>();g.add(p.getUniqueId());parties.put(p.getUniqueId(),g);saveParties();msg(p,"§aParty created.");
                }
                else if(args.length==4&&args[2].equalsIgnoreCase("invite")){Player t=Bukkit.getPlayerExact(args[3]);if(t==null||t.equals(p))msg(p,"§cPlayer not found.");else invite(p,t);}
                else if(args.length==3&&args[2].equalsIgnoreCase("accept"))acceptInvite(p);
                else if(args.length==3&&args[2].equalsIgnoreCase("leave"))leaveParty(p);
                else if(args.length==4&&args[2].equalsIgnoreCase("queue"))queueParty(p,args[3].toLowerCase(Locale.ROOT));
                else if(args.length==3&&args[2].equalsIgnoreCase("unqueue"))unqueueParty(p);
                else partyInfo(p);
            }
            case "shop" -> {
                String k=path(p.getUniqueId());
                if(args.length>=3&&args[2].equalsIgnoreCase("buy")) {
                    if(args.length<4){msg(p,"§eUse /adpvp advanced shop buy <flame|happy|endrod>.");return true;}
                    String type=args[3].toLowerCase(Locale.ROOT);
                    int cost=switch(type){case "flame"->100;case "happy"->150;case "endrod"->200;default->-1;};
                    if(cost<0){msg(p,"§cUnknown cosmetic.");return true;}
                    if(data.getBoolean(k+".unlocked."+type)){msg(p,"§eYou already own that effect.");return true;}
                    int points=data.getInt(k+".points");
                    if(points<cost){msg(p,"§cNot enough points. Need "+cost+"; you have "+points+".");return true;}
                    data.set(k+".points",points-cost);data.set(k+".unlocked."+type,true);save();
                    msg(p,"§aUnlocked §6"+type+" §afor §e"+cost+" points§a!");
                } else {
                    msg(p,"§6§lCOSMETIC SHOP §8| §fYour points: §e"+data.getInt(k+".points"));
                    msg(p,"§e/flame §7- 100 points | /happy §7- 150 points | /endrod §7- 200 points");
                    msg(p,"§7Buy with /adpvp advanced shop buy <effect>.");
                }
            }
            case "cosmetic" -> {
                if(args.length<3){msg(p,"§eUse /adpvp advanced cosmetic <none|flame|happy|endrod>");return true;}
                String type=args[2].toLowerCase(Locale.ROOT);
                if(!Set.of("none","flame","happy","endrod").contains(type)){msg(p,"§cUnknown cosmetic.");return true;}
                if(!type.equals("none")&&!data.getBoolean(path(p.getUniqueId())+".unlocked."+type)) {
                    msg(p,"§cYou do not own that effect. Visit /adpvp advanced shop.");return true;
                }
                data.set(path(p.getUniqueId())+".cosmetic",type);save();msg(p,"§aKill effect set to §6"+type+".");
            }
            case "top" -> {
                List<String> ids=data.getConfigurationSection("players")==null?new ArrayList<>():new ArrayList<>(data.getConfigurationSection("players").getKeys(false));
                ids.sort((a,b)->Integer.compare(data.getInt("players."+b+".seasonElo",1000),data.getInt("players."+a+".seasonElo",1000)));
                msg(p,"§6§lSEASON LEADERBOARD");
                for(int i=0;i<Math.min(10,ids.size());i++){String id=ids.get(i);OfflinePlayer op=Bukkit.getOfflinePlayer(UUID.fromString(id));msg(p,"§e#"+(i+1)+" §f"+(op.getName()==null?"Unknown":op.getName())+" §8- §6"+data.getInt("players."+id+".seasonElo",1000));}
            }
            default -> msg(p,"§eAdvanced: profile, season, history, replay, rematch, missions, party, cosmetic, top");
        }
        save();return true;
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        onlineSince.put(e.getPlayer().getUniqueId(),System.currentTimeMillis());
        dailyReset(e.getPlayer());
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        savePlaytime();onlineSince.remove(e.getPlayer().getUniqueId());
        comboTargets.remove(e.getPlayer().getUniqueId());combos.remove(e.getPlayer().getUniqueId());lastComboAt.remove(e.getPlayer().getUniqueId());
        saveParties();
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if(!(e.getEntity() instanceof Player victim))return;
        Player attacker=null;
        if(e.getDamager() instanceof Player p)attacker=p;
        else if(e.getDamager() instanceof org.bukkit.entity.Projectile projectile&&projectile.getShooter() instanceof Player p)attacker=p;
        if(attacker==null||attacker.equals(victim)||e.isCancelled())return;
        long now=System.currentTimeMillis();UUID aid=attacker.getUniqueId(),vid=victim.getUniqueId();
        if(!vid.equals(comboTargets.get(aid))||now-lastComboAt.getOrDefault(aid,0L)>2500L)combos.put(aid,0);
        comboTargets.put(aid,vid);lastComboAt.put(aid,now);
        int count=combos.merge(aid,1,Integer::sum);
        if(count>=2)attacker.sendActionBar(Component.text("§6§l"+count+" HIT COMBO §8» §f"+victim.getName()));
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player victim=e.getEntity(), killer=victim.getKiller();
        streaks.remove(victim.getUniqueId());
        combos.remove(victim.getUniqueId());comboTargets.remove(victim.getUniqueId());lastComboAt.remove(victim.getUniqueId());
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
        YamlConfiguration sessions=YamlConfiguration.loadConfiguration(playersFile);
        String mode=sessions.getString(victim.getUniqueId()+".active");
        String killerMode=sessions.getString(killer.getUniqueId()+".active");
        if(mode!=null&&mode.equals(killerMode)&&plugin instanceof AdPVP core&&core.isInMatch(killer.getUniqueId())&&core.isInMatch(victim.getUniqueId())) {
            saveMatchRecord(killer,victim,mode,true);
            saveMatchRecord(victim,killer,mode,false);
        }
        checkMissions(killer);
        if(plugin instanceof AdPVP core && core.getConfig().getBoolean("settings.seasonal-elo",true) && core.isInMatch(killer.getUniqueId()) && core.isInMatch(victim.getUniqueId())) changeElo(killer,victim);
        save();
    }
}
