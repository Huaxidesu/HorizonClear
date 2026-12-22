package dev.dsmnh.horizon.clear.util;
import static org.junit.Assert.*;
import org.junit.Test;
public class CleanupWarningStateTest {
 @Test public void countdownEmitsExactlyTwoWarnings(){
  CleanupWarningState w=new CleanupWarningState();int total=0;
  for(long rem=60;rem>=0;rem--){if(w.takeLongWarning(rem))total++;if(w.takeShortWarning(rem))total++;}
  assertEquals(2,total);
 }
 @Test public void newCycleCanWarnAgain(){
  CleanupWarningState w=new CleanupWarningState();assertTrue(w.takeLongWarning(59));assertTrue(w.takeShortWarning(9));w.reset();assertTrue(w.takeLongWarning(59));assertTrue(w.takeShortWarning(9));
 }
}
