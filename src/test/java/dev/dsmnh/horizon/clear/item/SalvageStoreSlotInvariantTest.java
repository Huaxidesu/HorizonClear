package dev.dsmnh.horizon.clear.item;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.Test;
import sun.misc.Unsafe;

/** Regression coverage for native inventory reuse followed by a cleanup salvage. */
public class SalvageStoreSlotInvariantTest {
    private static SalvageStore emptyStore() throws Exception {
        return emptyStore(2);
    }

    private static SalvageStore emptyStore(int capacity) throws Exception {
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        SalvageStore store = (SalvageStore) unsafe.allocateInstance(SalvageStore.class);
        set(store, "maxStacks", Integer.valueOf(capacity));
        set(store, "pub", new TreeMap<Integer, ItemStack>());
        set(store, "encoded", new HashMap<Integer, byte[]>());
        TreeSet<Integer> freeIds = new TreeSet<Integer>();
        for (int i = 0; i < capacity; i++) freeIds.add(Integer.valueOf(i));
        set(store, "freeIds", freeIds);
        set(store, "dirtyPages", new HashSet<Integer>());
        set(store, "retryPages", new java.util.concurrent.ConcurrentLinkedQueue<Integer>());
        set(store, "codec", new ItemBlobCodec() {
            @Override public byte[] encode(ItemStack stack) { return new byte[] { 2, 0 }; }
        });
        set(store, "bins", new java.util.ArrayList<org.bukkit.inventory.Inventory>());
        return store;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = SalvageStore.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object invoke(SalvageStore store, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = SalvageStore.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(store, args);
    }

    private static ItemStack stack(final Material material, int amount) {
        return new ItemStack(material, amount) {
            @Override public int getMaxStackSize() {
                if (material == Material.SNOW_BALL) return 16;
                if (material == Material.DIAMOND_SWORD) return 1;
                return super.getMaxStackSize();
            }
        };
    }

    /** Enough of Bukkit's Inventory for the native-mirror code; amounts may deliberately be illegal. */
    private static Inventory inventory(final int size) {
        final ItemStack[] slots = new ItemStack[size];
        InvocationHandler handler = new InvocationHandler() {
            public Object invoke(Object proxy, Method method, Object[] args) {
                String name = method.getName();
                if ("getItem".equals(name)) return slots[((Integer) args[0]).intValue()];
                if ("setItem".equals(name)) {
                    slots[((Integer) args[0]).intValue()] = args[1] == null ? null : (ItemStack) args[1];
                    return null;
                }
                if ("getSize".equals(name)) return Integer.valueOf(size);
                if ("getMaxStackSize".equals(name)) return Integer.valueOf(64);
                if ("equals".equals(name)) return Boolean.valueOf(proxy == args[0]);
                if ("hashCode".equals(name)) return Integer.valueOf(System.identityHashCode(proxy));
                if ("toString".equals(name)) return "TestBinInventory";
                Class<?> result = method.getReturnType();
                if (result == boolean.class) return Boolean.FALSE;
                if (result == int.class) return Integer.valueOf(0);
                return null;
            }
        };
        return (Inventory) Proxy.newProxyInstance(Inventory.class.getClassLoader(), new Class<?>[] { Inventory.class }, handler);
    }

    private static Object holder(int page, Inventory inv) throws Exception {
        Class<?> type = Class.forName("dev.dsmnh.horizon.clear.item.SalvageStore$BinHolder");
        java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(int.class);
        constructor.setAccessible(true);
        Object holder = constructor.newInstance(Integer.valueOf(page));
        Field field = type.getDeclaredField("inv");
        field.setAccessible(true);
        field.set(holder, inv);
        return holder;
    }

    private static void sync(SalvageStore store, Inventory inv, Object holder) throws Exception {
        Class<?> type = Class.forName("dev.dsmnh.horizon.clear.item.SalvageStore$BinHolder");
        Method method = SalvageStore.class.getDeclaredMethod("syncPage", new Class<?>[] { type });
        method.setAccessible(true);
        assertTrue(((Boolean) method.invoke(store, holder)).booleanValue());
    }

    @Test
    public void nativeChestMergeOfMax16ItemIsSplitIntoLegalStacks() throws Exception {
        SalvageStore store = emptyStore(8);
        Inventory inv = inventory(54);
        set(store, "bins", new ArrayList<Inventory>(Arrays.asList(inv)));
        assertTrue(store.addPublic(stack(Material.SNOW_BALL, 16), false));
        set(store, "stopping", Boolean.TRUE);
        // ContainerChest merges up to the chest's limit of 64, despite SNOWBALL's own limit of 16.
        inv.setItem(0, stack(Material.SNOW_BALL, 64));
        sync(store, inv, holder(0, inv));

        assertEquals(4, store.publicStacks());
        for (int i = 0; i < 4; i++) {
            assertEquals(16, inv.getItem(i).getAmount());
            assertEquals(Material.SNOW_BALL, inv.getItem(i).getType());
        }
        assertNull(inv.getItem(4));
    }

    @Test
    public void nativeChestMergeOfUnstackableToolIsSplitIntoSingles() throws Exception {
        SalvageStore store = emptyStore(8);
        Inventory inv = inventory(54);
        set(store, "bins", new ArrayList<Inventory>(Arrays.asList(inv)));
        assertTrue(store.addPublic(stack(Material.DIAMOND_SWORD, 1), false));
        set(store, "stopping", Boolean.TRUE);
        inv.setItem(0, stack(Material.DIAMOND_SWORD, 5));
        sync(store, inv, holder(0, inv));

        assertEquals(5, store.publicStacks());
        for (int i = 0; i < 5; i++) {
            assertEquals(1, inv.getItem(i).getAmount());
            assertEquals(Material.DIAMOND_SWORD, inv.getItem(i).getType());
        }
        assertNull(inv.getItem(5));
    }

    @Test
    public void singleOverflowFromRightClickIsMovedToNextFreeSlot() throws Exception {
        SalvageStore store = emptyStore(8);
        Inventory inv = inventory(54);
        set(store, "bins", new ArrayList<Inventory>(Arrays.asList(inv)));
        assertTrue(store.addPublic(stack(Material.SNOW_BALL, 16), false));
        set(store, "stopping", Boolean.TRUE);
        inv.setItem(0, stack(Material.SNOW_BALL, 17));
        sync(store, inv, holder(0, inv));

        assertEquals(2, store.publicStacks());
        assertEquals(16, inv.getItem(0).getAmount());
        assertEquals(1, inv.getItem(1).getAmount());
    }

    @Test
    public void reusedNativeSlotIsNotAllocatedAgainDuringCleanupSalvage() throws Exception {
        SalvageStore store = emptyStore();
        ItemStack diamonds = stack(Material.DIAMOND, 1);
        assertTrue(store.addPublic(diamonds, false));
        assertEquals(1, store.publicStacks());

        // Native inventory actions move the original stack out, then put a replacement into the same slot.
        invoke(store, "removeStored", new Class<?>[] { int.class }, Integer.valueOf(0));
        assertEquals(0, store.publicStacks());
        assertTrue((Boolean) invoke(store, "updateStored", new Class<?>[] { int.class, ItemStack.class }, Integer.valueOf(0), diamonds));

        // A cleanup salvage now asks for a fresh slot. Slot zero still contains a live stack.
        assertTrue(store.addPublic(stack(Material.CACTUS, 1), false));
        assertEquals(2, store.publicStacks());
        Field pub = SalvageStore.class.getDeclaredField("pub");
        pub.setAccessible(true);
        Map<?, ?> contents = (Map<?, ?>) pub.get(store);
        assertEquals(Material.DIAMOND, ((ItemStack) contents.get(Integer.valueOf(0))).getType());
        assertEquals(Material.CACTUS, ((ItemStack) contents.get(Integer.valueOf(1))).getType());
    }
}