package com.armsx3.core;

import android.view.Surface;

/** Java declarations for the official ARMSX3 1.8.2 JNI library. Keep names and signatures intact. */
public final class ARMSX3 {
    public native boolean openLibrary(String path);
    public native void setPrivateCacheDir(String path);
    public native boolean initialize(String root, String user, String soc);
    public native boolean startMainThreadProcessor();
    public native boolean processCompilationQueue();
    public native boolean installFw(int fd, long progressId);
    public native boolean surfaceEvent(Surface surface, int event);
    public native void surfaceSizeChanged(int width, int height);
    public native String settingsGet(String path);
    public native boolean settingsSet(String path, String value);
    public native int boot(String path);
    public native int getState();
    public native String getTitleId();
    public native long getPresentedFrames();
    public native String takeGameError();
    public native void kill();
    public native void pause();
    public native void resume();
    public native void setAppBackgrounded(boolean backgrounded);
    public native boolean overlayPadData(int port, int digital1, int digital2, int lx, int ly, int rx, int ry);
}
