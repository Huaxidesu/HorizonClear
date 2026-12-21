package dev.dsmnh.horizon.clear.util;
import static org.junit.Assert.*;
import org.junit.Test;
public class PingWindowTest {
 @Test public void firstRequestAllowedAndImmediateRepeatThrottled(){PingWindow w=new PingWindow(100,5000,4096);assertTrue(w.allow("a",1000));assertFalse(w.allow("a",1001));assertFalse(w.allow("a",1099));}
 @Test public void boundaryAllowsAtExactWindowEnd(){PingWindow w=new PingWindow(100,5000,4096);assertTrue(w.allow("a",1000));assertTrue(w.allow("a",1100));assertFalse(w.allow("a",1101));}
 @Test public void slidingWindowIsRefreshed(){PingWindow w=new PingWindow(100,5000,16);assertTrue(w.allow("a",0));assertFalse(w.allow("a",50));assertTrue(w.allow("a",100));assertFalse(w.allow("a",150));}
 @Test public void addressesAreIndependent(){PingWindow w=new PingWindow(100,5000,16);assertTrue(w.allow("a",0));assertTrue(w.allow("b",0));assertFalse(w.allow("a",5));}
 @Test public void expiredEntriesAreEvicted(){PingWindow w=new PingWindow(100,5000,16);assertTrue(w.allow("a",0));assertTrue(w.allow("b",4000));w.evictExpired(5000);assertEquals(1,w.size());assertTrue(w.allow("b",5001));assertFalse(w.allow("b",5002));}
 @Test public void mapStaysWithinBound(){PingWindow w=new PingWindow(100,5000,3);assertTrue(w.allow("a",0));assertTrue(w.allow("b",0));assertTrue(w.allow("c",0));assertTrue(w.allow("d",0));assertTrue(w.size()<=3);}
}
