package dev.dsmnh.horizon.clear.util;
/** Pure numeric policies shared by cleanup and guards; no server objects. */
public final class PolicyMath {
    private PolicyMath(){}
    public static long minimumTicks(int seconds){ return seconds<=0?0L:(long)seconds*20L; }
    public static boolean oldEnough(int ticksLived,int minSeconds){ return ticksLived>=minimumTicks(minSeconds); }
    public static boolean denseReached(int actual,int threshold){ return threshold>0 && actual>=threshold; }
    /** Alert threshold must be strictly below auto threshold when both are active. */
    public static int effectiveAutoThreshold(int alert,int auto){ return Math.max(alert+1,auto); }
    public static int clampPercent(int p){ return p<0?0:(p>100?100:p); }
    /** roll is an integer from 0 to 99. 0% always false, 100% always true. */
    public static boolean passesPercent(int percent,int roll){ int p=clampPercent(percent); if(p==0)return false; if(p==100)return true; return roll>=0 && roll<100 && roll<p; }
    public static long usedHeap(long total,long free){ return Math.max(0L,total-free); }
}
