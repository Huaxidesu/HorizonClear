package dev.dsmnh.horizon.clear.listener;

import dev.dsmnh.horizon.clear.HorizonClear;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Opt-in, budgeted density cleanup sharing MobCleaner's protection rules. */
public final class MobFarmLimiter implements Listener {
    private final HorizonClear plugin;
    private final long intervalNanos;
    private final int limit;
    private long nextRun;
    private World[] worlds; private int wi; private List<LivingEntity> current=new ArrayList<LivingEntity>(); private int ei;
    private long removedTotal, evaluated, candidates;

    public MobFarmLimiter(HorizonClear plg) {
        this.plugin=plg; this.intervalNanos=Math.max(5,HorizonClear.FarmCleanTime)*1000000000L; this.limit=Math.max(2,HorizonClear.FarmLimit); this.nextRun=System.nanoTime()+intervalNanos;
        plg.getLogger().info("[density] enabled intervalSeconds="+(intervalNanos/1000000000L)+" limit="+limit);
        plg.getServer().getPluginManager().registerEvents(this,(Plugin)plg);
        new BukkitRunnable(){ public void run(){ tick(); } }.runTaskTimer(plg,20L,1L);
    }
    private void tick(){
        long now=System.nanoTime();
        if(worlds==null && now>=nextRun){ worlds=Bukkit.getWorlds().toArray(new World[0]);wi=0;ei=0;current.clear();if(wi<worlds.length)current=new ArrayList<LivingEntity>(worlds[wi].getLivingEntities()); }
        if(worlds==null)return;
        long budget=2000000L; int batch=128; long start=System.nanoTime();
        while(wi<worlds.length){
            if(ei>=current.size()){ wi++;ei=0;current.clear(); if(wi<worlds.length)current=new ArrayList<LivingEntity>(worlds[wi].getLivingEntities()); continue; }
            if(batch<=0 || System.nanoTime()-start>budget)return;
            LivingEntity e=current.get(ei++);batch--;evaluated++;
            if(plugin.getMobCleaner()==null || !plugin.getMobCleaner().isDensityCandidate(e))continue;candidates++;
            int same=0; EntityType type=e.getType();
            for(Entity near:e.getNearbyEntities(0.5,3.0,0.5)) if(near instanceof LivingEntity && near.getType()==type)same++;
            if(same+1>=limit && e.isValid() && !e.isDead()){ e.remove();removedTotal++; }
        }
        worlds=null;nextRun=now+intervalNanos;
        if(evaluated>0){plugin.getLogger().info("[density] evaluated="+evaluated+" candidates="+candidates+" removed="+removedTotal+" limit="+limit);evaluated=0;candidates=0;removedTotal=0;}
    }
}
