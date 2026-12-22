package com.savedeck.app.player;

import android.content.Context;
import android.os.Build;
import android.os.Process;

import com.savedeck.app.R;
import com.savedeck.app.emulator.RetroArchCoreCatalog;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.savedeck.app.SaveDeckApplication.text;

/** The mirror accepts only Android Libretro-style keys. The payload uses the ARMSX3 Android ABI. */
final class Armsx3Core {
    static final String MIRROR_KEY = "armsx3_native_libretro_android.so";
    static final String JNI = "libarmsx3-jni.so";
    private static final String ABI = "arm64-v8a";
    // Pin the native pair: the package-specific JNI callbacks can change between upstream releases.
    private static final String DIGEST = "457ff39f4004da750e2a22a3c415d739a40f9db5b6ca2a863d2ebcb2b83c3abe";

    private Armsx3Core() {}

    static File directory(Context context) {
        return new File(BuiltinCoreManager.coresDir(context), "armsx3-" + DIGEST);
    }

    static boolean installed(Context context) {
        return complete(directory(context));
    }

    private static boolean complete(File dir) {
        File core = new File(dir, RetroArchCoreCatalog.ARMSX3);
        File jni = new File(dir, JNI);
        return core.length() == 94003560L && jni.length() == 404192L
                && BuiltinCoreManager.isValidElf(core, ABI) && BuiltinCoreManager.isValidElf(jni, ABI)
                && new File(dir, "Icons/ui/save.png").length() > 0;
    }

    // The legacy binary uses LSE atomics and RDM in static initializers, before openLibrary returns.
    private static boolean cpuSupported() {
        if (Build.VERSION.SDK_INT < 30 || !Process.is64Bit()) return false;
        try (DataInputStream in = new DataInputStream(new FileInputStream("/proc/self/auxv"))) {
            for (;;) {
                long type = Long.reverseBytes(in.readLong());
                long flags = Long.reverseBytes(in.readLong());
                if (type == 0) return false;
                long required = (1L << 8) | (1L << 12);
                if (type == 16) return (flags & required) == required;
            }
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    static synchronized File ensureInstalled(Context context, BuiltinCoreManager.ProgressListener progress)
            throws IOException {
        if (!cpuSupported()) throw new IOException(text(R.string.loc_core_armsx3_requirements));
        File dir = directory(context);
        File core = new File(dir, RetroArchCoreCatalog.ARMSX3);
        if (complete(dir)) return core;
        if (progress != null) progress.onProgress(text(R.string.loc_core_connecting_mirror), -1);
        BuiltinCoreMirror.Archive archive = BuiltinCoreMirror.resolve(ABI, MIRROR_KEY);
        if (!DIGEST.equals(archive.sha256)) throw new IOException(text(R.string.loc_core_mirror_checksum_failed));
        File temp = Files.createTempDirectory(dir.getParentFile().toPath(), "armsx3-install-").toFile();
        try {
            BuiltinCoreMirror.download(archive, progress, zip -> extract(zip, temp));
            if (!complete(temp)) throw new IOException(text(R.string.loc_core_mirror_arch_mismatch));
            BuiltinCoreManager.checkDownloadInterrupted();
            if (dir.exists()) BuiltinCoreManager.deleteTemporary(dir);
            Files.move(temp.toPath(), dir.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return core;
        } finally {
            BuiltinCoreManager.deleteTemporary(temp);
        }
    }

    private static void extract(ZipInputStream zip, File dir) throws IOException {
        for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
            BuiltinCoreManager.checkDownloadInterrupted();
            String name = entry.getName();
            boolean lib = name.equals(JNI) || name.equals(RetroArchCoreCatalog.ARMSX3);
            if (!lib && !name.matches("Icons/ui/(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_-]+[.]png")) continue;
            File file = new File(dir, name);
            Files.createDirectories(file.getParentFile().toPath());
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                if (lib && !file.setReadOnly()) throw new IOException(text(R.string.loc_core_mirror_auth_unavailable));
                long limit = lib ? 128L * 1024 * 1024 : 1024 * 1024;
                byte[] buffer = new byte[65536];
                for (int count; (count = zip.read(buffer)) != -1;) {
                    BuiltinCoreManager.checkDownloadInterrupted();
                    if ((limit -= count) < 0) throw new IOException(text(R.string.loc_core_file_too_large));
                    out.write(buffer, 0, count);
                }
            }
        }
    }

    static void installIcons(File source, File target) throws IOException {
        Files.createDirectories(target.toPath());
        File[] files = source.listFiles();
        if (files == null) throw new IOException(text(R.string.loc_core_mirror_checksum_failed));
        for (File file : files) {
            File to = new File(target, file.getName());
            if (file.isDirectory()) installIcons(file, to);
            else if (file.length() != to.length())
                Files.copy(file.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
