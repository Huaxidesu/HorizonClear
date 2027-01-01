package dev.dsmnh.horizon.clear.item;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public class BinCompactorTest {
    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    private static BinCompactor.Entry entry(int source, byte[] identity, int max, int amount) {
        return new BinCompactor.Entry(source, identity, max, amount);
    }

    private static BinCompactor.Entry outputEntry(BinCompactor.Placement p, List<BinCompactor.Entry> input) {
        for (BinCompactor.Entry e : input) {
            if (e.sourceId == p.sourceId) return new BinCompactor.Entry(p.targetId, e.identity, e.maxStack, p.amount);
        }
        throw new AssertionError("placement has unknown source " + p.sourceId);
    }

    private static String amounts(BinCompactor.Plan plan) {
        StringBuilder b = new StringBuilder();
        for (BinCompactor.Placement p : plan.placements) {
            if (b.length() > 0) b.append(',');
            b.append(p.amount);
        }
        return b.toString();
    }

    private static String sources(BinCompactor.Plan plan) {
        StringBuilder b = new StringBuilder();
        for (BinCompactor.Placement p : plan.placements) {
            if (b.length() > 0) b.append(',');
            b.append(p.sourceId);
        }
        return b.toString();
    }

    private static BinCompactor.Entry findSource(List<BinCompactor.Entry> input, int sourceId) {
        for (BinCompactor.Entry e : input) if (e.sourceId == sourceId) return e;
        throw new AssertionError("missing source " + sourceId);
    }

    @Test
    public void mergesPartialStacksAcrossPages() {
        List<BinCompactor.Entry> input = Arrays.asList(
                entry(2, bytes(0x41, 0x01), 64, 10),
                entry(47, bytes(0x41, 0x01), 64, 20),
                entry(130, bytes(0x41, 0x01), 64, 30));
        BinCompactor.Plan plan = BinCompactor.plan(input);
        assertEquals(1, plan.placements.size());
        BinCompactor.Placement only = plan.placements.get(0);
        assertEquals(0, only.targetId);
        assertEquals(2, only.sourceId);
        assertEquals(60, only.amount);
        assertEquals(3, plan.beforeStacks);
        assertEquals(1, plan.afterStacks);
        assertEquals(2, plan.reclaimedStacks);
        assertTrue(plan.changed);
    }

    @Test
    public void emitsFullStacksBeforeRemainder() {
        List<BinCompactor.Entry> input = Arrays.asList(
                entry(20, bytes(0x10), 64, 40),
                entry(5, bytes(0x10), 64, 50),
                entry(9, bytes(0x10), 64, 40));
        BinCompactor.Plan plan = BinCompactor.plan(input);
        assertEquals("64,64,2", amounts(plan));
        assertEquals("5,5,5", sources(plan));
        assertEquals(3, plan.beforeStacks);
        assertEquals(3, plan.afterStacks);
        assertEquals(0, plan.reclaimedStacks);
        for (int i = 0; i < plan.placements.size(); i++) assertEquals(i, plan.placements.get(i).targetId);
        assertTrue(plan.changed);
    }

    @Test
    public void keepsDifferentIdentitySeparate() {
        byte[] renamed = bytes(0x41, 0x02, 0x6e);
        byte[] plain = bytes(0x41, 0x02);
        List<BinCompactor.Entry> input = Arrays.asList(
                entry(7, renamed, 64, 5),
                entry(4, plain, 64, 5));
        BinCompactor.Plan plan = BinCompactor.plan(input);
        assertEquals(2, plan.afterStacks);
        assertEquals("4,7", sources(plan));
        assertEquals("5,5", amounts(plan));
        assertArrayEquals(plain, findSource(input, plan.placements.get(0).sourceId).identity);
        assertArrayEquals(renamed, findSource(input, plan.placements.get(1).sourceId).identity);
        assertEquals(0, plan.reclaimedStacks);
    }

    @Test
    public void neverMergesUnstackables() {
        List<BinCompactor.Entry> input = Arrays.asList(
                entry(9, bytes(0x55, 0x01), 1, 1),
                entry(3, bytes(0x55, 0x01), 1, 1));
        BinCompactor.Plan plan = BinCompactor.plan(input);
        assertEquals("1,1", amounts(plan));
        assertEquals("3,9", sources(plan));
        assertEquals(2, plan.afterStacks);
        assertEquals(0, plan.reclaimedStacks);
    }

    @Test
    public void ordersFullStacksThenRemnantsByIdentity() {
        List<BinCompactor.Entry> input = Arrays.asList(
                entry(30, bytes(0x02), 1, 1),
                entry(20, bytes(0x80), 64, 40),
                entry(10, bytes(0x01), 64, 64),
                entry(25, bytes(0x7f), 64, 40),
                entry(15, bytes(0x80), 64, 25),
                entry(40, bytes(0x90), 1, 1),
                entry(18, bytes(0x7f), 64, 30));
        BinCompactor.Plan plan = BinCompactor.plan(input);
        assertEquals("64,64,64,1,6,1,1", amounts(plan));
        assertEquals("10,18,15,30,18,15,40", sources(plan));
        for (int i = 0; i < plan.placements.size(); i++) assertEquals(i, plan.placements.get(i).targetId);
        assertEquals(7, plan.beforeStacks);
        assertEquals(7, plan.afterStacks);
        assertEquals(0, plan.reclaimedStacks);
    }

    @Test
    public void planningIsDeterministicAndIdempotent() {
        List<BinCompactor.Entry> original = new ArrayList<BinCompactor.Entry>(Arrays.asList(
                entry(30, bytes(0x7f), 64, 40),
                entry(2, bytes(0x01), 16, 13),
                entry(9, bytes(0x80), 1, 1),
                entry(14, bytes(0x7f), 64, 5),
                entry(5, bytes(0x80), 1, 1)));
        BinCompactor.Plan expected = BinCompactor.plan(original);
        Random random = new Random(481516L);
        for (int round = 0; round < 40; round++) {
            List<BinCompactor.Entry> shuffled = new ArrayList<BinCompactor.Entry>(original);
            Collections.shuffle(shuffled, random);
            BinCompactor.Plan actual = BinCompactor.plan(shuffled);
            assertEquals(amounts(expected), amounts(actual));
            assertEquals(sources(expected), sources(actual));
            assertEquals(expected.changed, actual.changed);
        }
        List<BinCompactor.Entry> outputs = new ArrayList<BinCompactor.Entry>();
        for (BinCompactor.Placement p : expected.placements) outputs.add(outputEntry(p, original));
        BinCompactor.Plan again = BinCompactor.plan(outputs);
        assertFalse(again.changed);
        assertEquals(expected.placements.size(), again.placements.size());
        for (int i = 0; i < outputs.size(); i++) {
            assertEquals(i, again.placements.get(i).targetId);
            assertEquals(outputs.get(i).sourceId, again.placements.get(i).sourceId);
            assertEquals(outputs.get(i).amount, again.placements.get(i).amount);
        }
    }

    @Test
    public void alreadyCompactedOrEmptyIsNoOp() {
        BinCompactor.Plan empty = BinCompactor.plan(Collections.<BinCompactor.Entry>emptyList());
        assertFalse(empty.changed);
        assertTrue(empty.placements.isEmpty());
        assertEquals(0, empty.beforeStacks);
        assertEquals(0, empty.afterStacks);
        assertEquals(0, empty.reclaimedStacks);

        BinCompactor.Entry single = entry(0, bytes(0x11), 64, 64);
        assertFalse(BinCompactor.plan(Collections.singletonList(single)).changed);

        List<BinCompactor.Entry> arranged = Arrays.asList(
                entry(0, bytes(0x10), 16, 16),
                entry(1, bytes(0x11), 16, 16),
                entry(2, bytes(0x20), 1, 1),
                entry(3, bytes(0x30), 64, 3));
        assertFalse(BinCompactor.plan(arranged).changed);

        List<BinCompactor.Entry> alreadySplit = Arrays.asList(
                entry(0, bytes(0x41), 64, 64),
                entry(1, bytes(0x41), 64, 64));
        BinCompactor.Plan split = BinCompactor.plan(alreadySplit);
        assertEquals("64,64", amounts(split));
        assertEquals("0,0", sources(split));
        assertFalse(split.changed);
    }

    @Test
    public void randomInputsConserveEveryItemCount() {
        final byte[][] identities = {bytes(0x01), bytes(0x80), bytes(0x10, 0xff), bytes(0x10, 0x7f), bytes(0x21), bytes(0x99, 0x00)};
        final int[] limits = {1, 1, 16, 16, 64, 64};
        for (int seed = 0; seed < 120; seed++) {
            Random random = new Random(2026122700L + seed);
            int count = 1 + random.nextInt(160);
            List<BinCompactor.Entry> input = new ArrayList<BinCompactor.Entry>();
            for (int i = 0; i < count; i++) {
                int k = random.nextInt(identities.length);
                int max = limits[k];
                input.add(entry(i, identities[k], max, 1 + random.nextInt(max)));
            }
            Map<Integer, Long> before = new HashMap<Integer, Long>();
            int[] identityIndex = new int[input.size()];
            for (int i = 0; i < input.size(); i++) {
                int found = -1;
                for (int k = 0; k < identities.length; k++) if (Arrays.equals(identities[k], input.get(i).identity)) found = k;
                identityIndex[i] = found;
                Long old = before.get(found);
                before.put(found, (old == null ? 0L : old.longValue()) + input.get(i).amount);
            }
            BinCompactor.Plan plan = BinCompactor.plan(input);
            assertTrue("output cannot grow", plan.afterStacks <= plan.beforeStacks);
            assertEquals(input.size(), plan.beforeStacks);
            assertEquals(plan.beforeStacks - plan.afterStacks, plan.reclaimedStacks);
            assertEquals(plan.afterStacks, plan.placements.size());
            Map<Integer, Long> after = new HashMap<Integer, Long>();
            Map<Integer, Integer> groups = new HashMap<Integer, Integer>();
            for (int i = 0; i < plan.placements.size(); i++) {
                BinCompactor.Placement p = plan.placements.get(i);
                assertEquals(i, p.targetId);
                BinCompactor.Entry source = findSource(input, p.sourceId);
                int k = identityIndex[source.sourceId];
                assertTrue("amount must be positive", p.amount >= 1);
                assertTrue("amount within item limit", p.amount <= limits[k]);
                Long old = after.get(k);
                after.put(k, (old == null ? 0L : old.longValue()) + p.amount);
                Integer n = groups.get(k);
                groups.put(k, n == null ? 1 : n.intValue() + 1);
            }
            for (int k = 0; k < identities.length; k++) {
                long total = before.get(k) == null ? 0L : before.get(k).longValue();
                long output = after.get(k) == null ? 0L : after.get(k).longValue();
                assertEquals("total at identity " + k + " seed " + seed, total, output);
                int expectedGroups = (int) ((total + limits[k] - 1) / limits[k]);
                int actualGroups = groups.get(k) == null ? 0 : groups.get(k).intValue();
                assertEquals("no stackable pair left behind, identity " + k + " seed " + seed, expectedGroups, actualGroups);
                assertEquals(total == 0, actualGroups == 0);
            }
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInconsistentStackLimitForSameStackableIdentity() {
        BinCompactor.plan(Arrays.asList(entry(0, bytes(0x42), 64, 10), entry(1, bytes(0x42), 16, 5)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAmountAboveStackLimit() {
        BinCompactor.plan(Collections.singletonList(entry(0, bytes(0x42), 64, 65)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsTotalBeyondIntRange() {
        BinCompactor.plan(Arrays.asList(
                entry(0, bytes(0x42), Integer.MAX_VALUE, Integer.MAX_VALUE),
                entry(1, bytes(0x42), Integer.MAX_VALUE, Integer.MAX_VALUE)));
    }
}
