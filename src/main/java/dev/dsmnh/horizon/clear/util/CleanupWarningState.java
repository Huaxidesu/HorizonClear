package dev.dsmnh.horizon.clear.util;
/** Edge-triggered warnings for one cleanup countdown. */
public final class CleanupWarningState {
    private boolean longSent, shortSent;
    public void reset(){longSent=false;shortSent=false;}
    public boolean takeLongWarning(long secondsRemaining){if(secondsRemaining<=60&&!longSent){longSent=true;return true;}return false;}
    public boolean takeShortWarning(long secondsRemaining){if(secondsRemaining<=10&&!shortSent){shortSent=true;return true;}return false;}
}
