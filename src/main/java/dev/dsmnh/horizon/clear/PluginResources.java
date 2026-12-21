package dev.dsmnh.horizon.clear;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.bukkit.plugin.java.JavaPlugin;

/** Extracts bundled defaults without relying on parent-first classloader resource lookup. */
public final class PluginResources {
    private PluginResources(){}
    public static void ensure(JavaPlugin plugin, String name) {
        File dir=plugin.getDataFolder(); if(!dir.exists()) dir.mkdirs();
        File out=new File(dir,name); if(out.isFile()) return;
        try {
            File jar=new File(plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
            JarFile jf=new JarFile(jar); try {
                JarEntry e=jf.getJarEntry(name); if(e==null) throw new IllegalStateException("resource missing: "+name);
                InputStream in=jf.getInputStream(e); try { Files.copy(in,out.toPath(),StandardCopyOption.REPLACE_EXISTING); } finally { in.close(); }
            } finally { jf.close(); }
        } catch(Throwable t) { plugin.getLogger().warning("[HorizonClear] 提取默认资源失败 "+name+": "+t); }
    }
}
