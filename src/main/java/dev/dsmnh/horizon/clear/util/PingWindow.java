package dev.dsmnh.horizon.clear.util;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe sliding-window admission for repeating keys such as asynchronously delivered pings. */
public final class PingWindow {
    private final long windowMs, idleMs; private final int maxKeys;
    private final ConcurrentHashMap<String,Long> lastSeen=new ConcurrentHashMap<String,Long>();
    public PingWindow(long windowMs,long idleMs,int maxKeys){this.windowMs=windowMs;this.idleMs=idleMs;this.maxKeys=maxKeys;}
    /** Records now for key and returns false only when the previous accepted timestamp is inside the window. */
    public synchronized boolean allow(String key,long now){
        Long previous=lastSeen.get(key);
        if(previous!=null){long delta=now-previous.longValue();if(delta>=0L&&delta<windowMs)return false;}
        lastSeen.put(key,Long.valueOf(now));
        if(lastSeen.size()>maxKeys){evictExpired(now,1000L);if(lastSeen.size()>maxKeys)lastSeen.clear();}
        return true;
    }
    public void evictExpired(long now){evictExpired(now,idleMs);}
    private void evictExpired(long now,long idle){Iterator<Map.Entry<String,Long>> it=lastSeen.entrySet().iterator();while(it.hasNext()){Long t=it.next().getValue();if(t==null||now-t.longValue()>=idle)it.remove();}}
    public int size(){return lastSeen.size();}
}
