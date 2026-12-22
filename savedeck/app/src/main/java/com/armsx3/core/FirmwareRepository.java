package com.armsx3.core;

/** ARMSX3 reports extraction before its asynchronous firmware compilation starts. */
public final class FirmwareRepository {
    public static volatile String version;

    public static void onFirmwareInstalled(String installed) { version = installed; }
    public static void onFirmwareCompiled(String compiled) { version = compiled; }
}
