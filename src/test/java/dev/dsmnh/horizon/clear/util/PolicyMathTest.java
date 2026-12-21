package dev.dsmnh.horizon.clear.util;
import static org.junit.Assert.*;
import org.junit.Test;
public class PolicyMathTest {
 @Test public void ageUsesTicksAndZeroAllowsAll(){ assertEquals(0,PolicyMath.minimumTicks(0));assertEquals(600,PolicyMath.minimumTicks(30));assertTrue(PolicyMath.oldEnough(600,30));assertFalse(PolicyMath.oldEnough(599,30));}
 @Test public void denseThresholdNeedsPositive(){assertFalse(PolicyMath.denseReached(999,0));assertTrue(PolicyMath.denseReached(500,500));}
 @Test public void autoThresholdCannotPreemptAlert(){assertEquals(501,PolicyMath.effectiveAutoThreshold(500,500));assertEquals(600,PolicyMath.effectiveAutoThreshold(500,600));}
 @Test public void percentBoundaryIsExact(){assertFalse(PolicyMath.passesPercent(0,0));assertTrue(PolicyMath.passesPercent(100,99));int pass=0;for(int r=0;r<100;r++)if(PolicyMath.passesPercent(37,r))pass++;assertEquals(37,pass);}
 @Test public void invalidPercentClamped(){assertEquals(0,PolicyMath.clampPercent(-3));assertEquals(100,PolicyMath.clampPercent(900));assertFalse(PolicyMath.passesPercent(-1,50));assertTrue(PolicyMath.passesPercent(130,99));}
 @Test public void heapEstimateNeverNegative(){assertEquals(70,PolicyMath.usedHeap(100,30));assertEquals(0,PolicyMath.usedHeap(100,130));}
}
