package com.armsx3.core;

/** Called by the ARMSX3 JNI dispatcher and firmware compilation thread. */
public final class ProgressRepository {
    public interface Listener {
        boolean report(long id, long value, long maximum, String message);
    }

    public static volatile Listener listener;

    public static boolean onProgressEvent(long id, long value, long maximum, String message) {
        Listener current = listener;
        return current != null && current.report(id, value, maximum, message);
    }
}
