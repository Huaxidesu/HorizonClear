package dev.dsmnh.horizon.clear.item;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.DataInput;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.Charset;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/** Per-stack immutable blob codec. Native 1.7.10 item NBT is preferred; YAML is a compatibility fallback. */
public class ItemBlobCodec {
    private static final Charset UTF8=Charset.forName("UTF-8");
    private final NativeCodec nativeCodec; private final AtomicBoolean warned=new AtomicBoolean();
    public ItemBlobCodec(){ NativeCodec c=null; try{c=new NativeCodec();}catch(Throwable t){System.err.println("[肥猫的大胃袋] 原生物品 NBT 编解码不可用，使用兼容编码: "+t);} this.nativeCodec=c; }
    public boolean nativeAvailable(){return nativeCodec!=null;}
    public byte[] encode(ItemStack stack){ // overridable only to isolate storage tests from the server item factory
        if(nativeCodec!=null){try{byte[] raw=nativeCodec.encode(stack);byte[] out=new byte[raw.length+1];out[0]=1;System.arraycopy(raw,0,out,1,raw.length);return out;}catch(Throwable t){if(warned.compareAndSet(false,true))System.err.println("[肥猫的大胃袋] 原生 NBT 编码失败，当前物品使用兼容编码: "+t);}}
        try{return fallbackEncode(stack);}catch(Throwable t){throw new IllegalStateException("物品无法序列化",t);}
    }
    public ItemStack decode(byte[] blob) throws Exception{
        if(blob==null||blob.length<2)throw new IllegalArgumentException("empty item blob");
        byte[] raw=new byte[blob.length-1];System.arraycopy(blob,1,raw,0,raw.length);
        if(blob[0]==1){ if(nativeCodec==null)throw new IllegalStateException("原生 NBT 数据存在但编解码不可用"); return nativeCodec.decode(raw); }
        if(blob[0]==2){YamlConfiguration y=new YamlConfiguration();y.loadFromString(new String(raw,UTF8));ItemStack s=y.getItemStack("item");if(s==null)throw new IllegalStateException("兼容编码内容为空");return s;}
        throw new IllegalArgumentException("未知物品编码格式 "+blob[0]);
    }
    private static byte[] fallbackEncode(ItemStack stack)throws Exception{
        YamlConfiguration y=new YamlConfiguration();y.set("item",stack.clone());String text=y.saveToString();byte[] body=text.getBytes(UTF8);byte[] out=new byte[body.length+1];out[0]=2;System.arraycopy(body,0,out,1,body.length);return out;
    }

    private static final class NativeCodec {
        final Method asNms,asBukkit,writeToNbt,loadFromNbt,nbtWrite,nbtRead; final Constructor<?> newCompound;
        NativeCodec()throws Exception{
            Class<?> craft=Class.forName("org.bukkit.craftbukkit.v1_7_R4.inventory.CraftItemStack");
            Method nms=null,bukkit=null;
            for(Method m:craft.getMethods()){if(!Modifier.isStatic(m.getModifiers())||m.getParameterTypes().length!=1)continue;Class<?> r=m.getReturnType(),p=m.getParameterTypes()[0];if(p==ItemStack.class&&r.getName().equals("net.minecraft.item.ItemStack")&&m.getName().equals("asNMSCopy"))nms=m;if(p.getName().equals("net.minecraft.item.ItemStack")&&ItemStack.class.isAssignableFrom(r)&&(m.getName().equals("asBukkitCopy")||m.getName().equals("asCraftMirror")))bukkit=m;}
            if(nms==null||bukkit==null)throw new NoSuchMethodException("CraftItemStack copy bridge");
            Class<?> nmsItem=nms.getReturnType();
            Class<?> compound=Class.forName("net.minecraft.nbt.NBTTagCompound");Class<?> nbtBase=Class.forName("net.minecraft.nbt.NBTBase");
            Method write=findParam(nmsItem,false,compound,"writeToNBT","func_77955_b");Method load=findParam(nmsItem,true,compound,"loadItemStackFromNBT","func_77949_a");if(write==null||load==null||write.getReturnType()!=compound)throw new NoSuchMethodException("ItemStack NBT bridge");
            Class<?> tools=Class.forName("net.minecraft.nbt.CompressedStreamTools");Method w=null,r=null;
            for(Method m:tools.getDeclaredMethods()){if(!Modifier.isStatic(m.getModifiers()))continue;Class<?>[] p=m.getParameterTypes();if(m.getReturnType()==compound&&p.length==1&&(p[0]==DataInput.class||p[0]==DataInputStream.class)){r=m;break;}}
            if(r==null)for(Method m:tools.getDeclaredMethods()){if(!Modifier.isStatic(m.getModifiers()))continue;Class<?>[] p=m.getParameterTypes();if(m.getReturnType()==compound&&p.length==1&&InputStream.class.isAssignableFrom(p[0])){r=m;break;}}
            if(r==null)throw new NoSuchMethodException("NBT read bridge");
            for(Method m:tools.getDeclaredMethods()){if(!Modifier.isStatic(m.getModifiers()))continue;Class<?>[] p=m.getParameterTypes();if(p.length==2&&p[0].isAssignableFrom(compound)&&(p[1]==DataOutput.class||p[1]==DataOutputStream.class)&&m.getReturnType()==void.class){w=m;break;}}
            if(w==null)throw new NoSuchMethodException("NBT write tools bridge");
            w.setAccessible(true);r.setAccessible(true);
            this.asNms=nms;this.asBukkit=bukkit;this.writeToNbt=write;this.loadFromNbt=load;this.nbtWrite=w;this.nbtRead=r;this.newCompound=compound.getConstructor();
        }
        private static Method find(Class<?> c,String...names){for(String n:names)for(Method m:c.getMethods())if(m.getName().equals(n))return m;return null;}
        private static Method findParam(Class<?> c,boolean requireStatic,Class<?> parameter,String...names){for(String n:names)for(Method m:c.getMethods())if(m.getName().equals(n)&&m.getParameterTypes().length==1&&m.getParameterTypes()[0]==parameter&&(!requireStatic||Modifier.isStatic(m.getModifiers())))return m;return null;}
        private static Method findDeclared(Class<?> c,String...names){for(Class<?> k=c;k!=null&&k!=Object.class;k=k.getSuperclass())for(String n:names)for(Method m:k.getDeclaredMethods())if(m.getName().equals(n)&&m.getParameterTypes().length==1)return m;return null;}
        byte[] encode(ItemStack stack)throws Exception{
            Object nmsItem=asNms.invoke(null,stack.clone());if(nmsItem==null)throw new IllegalStateException("asNMSCopy returned null");Object tag=newCompound.newInstance();Object result=writeToNbt.invoke(nmsItem,tag);if(result!=null)tag=result;
            ByteArrayOutputStream bytes=new ByteArrayOutputStream(128);DataOutputStream out=new DataOutputStream(bytes);try{nbtWrite.invoke(null,tag,out);}finally{out.close();}return bytes.toByteArray();
        }
        ItemStack decode(byte[] raw)throws Exception{
            Object tag;if(nbtRead.getParameterTypes()[0]==InputStream.class){tag=nbtRead.invoke(null,new ByteArrayInputStream(raw));}else{tag=nbtRead.invoke(null,new DataInputStream(new ByteArrayInputStream(raw)));}
            if(tag==null)throw new IllegalStateException("NBT read returned null");Object nmsItem=loadFromNbt.invoke(null,tag);if(nmsItem==null)throw new IllegalStateException("loadItemStackFromNBT returned null");ItemStack s=(ItemStack)asBukkit.invoke(null,nmsItem);if(s==null)throw new IllegalStateException("asBukkitCopy returned null");return s;
        }
    }
}
