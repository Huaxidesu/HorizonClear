package dev.dsmnh.horizon.clear.item;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Pure deterministic planner: merges legal stacks, orders them and compacts toward slot zero. */
public final class BinCompactor {
    private BinCompactor() {}

    public static final class Entry {
        public final int sourceId;
        public final byte[] identity;
        public final int maxStack;
        public final int amount;

        public Entry(int sourceId, byte[] identity, int maxStack, int amount) {
            if (sourceId < 0) throw new IllegalArgumentException("sourceId must be non-negative");
            if (identity == null) throw new IllegalArgumentException("identity must not be null");
            if (maxStack < 1) throw new IllegalArgumentException("maxStack must be positive");
            if (amount < 1 || amount > maxStack) throw new IllegalArgumentException("amount outside 1..maxStack");
            this.sourceId = sourceId;
            this.identity = identity.clone();
            this.maxStack = maxStack;
            this.amount = amount;
        }
    }

    public static final class Placement {
        public final int targetId;
        public final int sourceId;
        public final int amount;

        Placement(int targetId, int sourceId, int amount) {
            this.targetId = targetId;
            this.sourceId = sourceId;
            this.amount = amount;
        }
    }

    public static final class Plan {
        public final List<Placement> placements;
        public final int beforeStacks;
        public final int afterStacks;
        public final int reclaimedStacks;
        public final boolean changed;

        Plan(List<Placement> placements, int beforeStacks, boolean changed) {
            this.placements = Collections.unmodifiableList(new ArrayList<Placement>(placements));
            this.beforeStacks = beforeStacks;
            this.afterStacks = this.placements.size();
            this.reclaimedStacks = beforeStacks - this.afterStacks;
            this.changed = changed;
        }
    }

    private static final class Group {
        final byte[] identity;
        final int maxStack;
        int sourceId;
        long total;

        Group(int sourceId, byte[] identity, int maxStack, int amount) {
            this.sourceId = sourceId;
            this.identity = identity;
            this.maxStack = maxStack;
            this.total = amount;
        }
    }

    private static final class Output {
        final int targetId;
        final int sourceId;
        final int amount;
        final byte[] identity;
        final int maxStack;

        Output(int targetId, int sourceId, int amount, byte[] identity, int maxStack) {
            this.targetId = targetId;
            this.sourceId = sourceId;
            this.amount = amount;
            this.identity = identity;
            this.maxStack = maxStack;
        }
    }

    private static final Comparator<byte[]> UNSIGNED_IDENTITY = new Comparator<byte[]>() {
        public int compare(byte[] left, byte[] right) {
            int common = Math.min(left.length, right.length);
            for (int i = 0; i < common; i++) {
                int a = left[i] & 0xff;
                int b = right[i] & 0xff;
                if (a != b) return a - b;
            }
            return left.length - right.length;
        }
    };

    private static final Comparator<Output> SECOND_SEGMENT = new Comparator<Output>() {
        public int compare(Output left, Output right) {
            int byIdentity = UNSIGNED_IDENTITY.compare(left.identity, right.identity);
            if (byIdentity != 0) return byIdentity;
            if (left.maxStack == 1 && right.maxStack == 1) return left.sourceId - right.sourceId;
            int byLimit = left.maxStack < right.maxStack ? -1 : (left.maxStack == right.maxStack ? 0 : 1);
            if (byLimit != 0) return byLimit;
            return left.sourceId - right.sourceId;
        }
    };

    public static Plan plan(List<Entry> entries) {
        if (entries == null) throw new IllegalArgumentException("entries must not be null");
        int before = entries.size();
        if (before == 0) return new Plan(Collections.<Placement>emptyList(), 0, false);
        Set<Integer> seenSources = new HashSet<Integer>();
        TreeMap<byte[], Group> groups = new TreeMap<byte[], Group>(UNSIGNED_IDENTITY);
        List<Output> fullStacks = new ArrayList<Output>();
        List<Output> secondSegment = new ArrayList<Output>();
        for (Entry entry : entries) {
            if (entry == null) throw new IllegalArgumentException("entry must not be null");
            if (!seenSources.add(Integer.valueOf(entry.sourceId))) throw new IllegalArgumentException("duplicate sourceId " + entry.sourceId);
            byte[] identity = entry.identity.clone();
            if (entry.maxStack == 1) {
                secondSegment.add(new Output(-1, entry.sourceId, 1, identity, 1));
                continue;
            }
            Group group = groups.get(identity);
            if (group == null) {
                group = new Group(entry.sourceId, identity, entry.maxStack, entry.amount);
                groups.put(identity, group);
            } else {
                if (group.maxStack != entry.maxStack) throw new IllegalArgumentException("same identity has inconsistent stack limits");
                group.total += entry.amount;
                if (group.total > Integer.MAX_VALUE) throw new IllegalArgumentException("total amount exceeds integer range");
                if (entry.sourceId < group.sourceId) group.sourceId = entry.sourceId;
            }
        }
        for (Group group : groups.values()) {
            int full = (int) (group.total / group.maxStack);
            int remainder = (int) (group.total % group.maxStack);
            for (int i = 0; i < full; i++) fullStacks.add(new Output(-1, group.sourceId, group.maxStack, group.identity, group.maxStack));
            if (remainder > 0) secondSegment.add(new Output(-1, group.sourceId, remainder, group.identity, group.maxStack));
        }
        Collections.sort(secondSegment, SECOND_SEGMENT);

        List<Output> ordered = new ArrayList<Output>(fullStacks.size() + secondSegment.size());
        ordered.addAll(fullStacks);
        ordered.addAll(secondSegment);
        List<Placement> placements = new ArrayList<Placement>(ordered.size());
        List<Output> targets = new ArrayList<Output>(ordered.size());
        for (Output output : ordered) {
            int targetId = placements.size();
            placements.add(new Placement(targetId, output.sourceId, output.amount));
            targets.add(new Output(targetId, output.sourceId, output.amount, output.identity, output.maxStack));
        }

        boolean changed = false;
        if (placements.size() != before) {
            changed = true;
        } else {
            Map<Integer, Entry> bySource = new HashMap<Integer, Entry>();
            for (Entry entry : entries) bySource.put(Integer.valueOf(entry.sourceId), entry);
            for (int i = 0; i < placements.size(); i++) {
                Placement p = placements.get(i);
                Output wanted = targets.get(i);
                Entry current = bySource.get(Integer.valueOf(p.targetId));
                if (current == null || current.amount != wanted.amount || current.maxStack != wanted.maxStack
                        || !Arrays.equals(current.identity, wanted.identity)) {
                    changed = true;
                    break;
                }
            }
        }
        return new Plan(placements, before, changed);
    }
}
