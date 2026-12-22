package com.savedeck.app.player;

import android.content.Context;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.armsx3.core.ARMSX3;
import com.armsx3.core.FirmwareRepository;
import com.armsx3.core.ProgressRepository;
import com.savedeck.app.R;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.savedeck.app.SaveDeckApplication.text;
import static com.savedeck.app.player.SavePlayerNative.*;

/** Only used in :armsx3. The two JNI dispatch loops live as long as that process. */
final class Armsx3Runtime {
    static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static ARMSX3 instance;
    private static CountDownLatch compiler;

    private Armsx3Runtime() {}

    static File root(Context context) {
        return new File(context.getFilesDir(), "armsx3");
    }

    static boolean firmwareReady(Context context) {
        File root = root(context);
        return new File(root, "firmware.ready").isFile()
                && new File(root, "config/dev_flash/vsh/module/vsh.self").length() > 0;
    }

    static ARMSX3 open(Context context, File core) throws IOException {
        // After a timeout, the native compiler may still hold the VM.
        if (compiler != null && compiler.getCount() != 0)
            throw new IOException(text(R.string.ps3_compile_timeout));
        if (instance != null) return instance;
        File base = root(context);
        File libs = core.getParentFile();
        File cache = new File(context.getCacheDir(), "armsx3");
        Files.createDirectories(cache.toPath());
        Armsx3Core.installIcons(new File(libs, "Icons"), new File(base, "config/Icons"));
        System.load(new File(libs, Armsx3Core.JNI).getAbsolutePath());
        ARMSX3 api = new ARMSX3();
        if (!api.openLibrary(core.getAbsolutePath())) throw new IOException(text(R.string.ps3_native_error));
        api.setPrivateCacheDir(cache.getAbsolutePath());
        if (!api.initialize(base.getAbsolutePath() + "/", "00000001", Build.HARDWARE))
            throw new IOException(text(R.string.ps3_native_error));
        startPump(api::startMainThreadProcessor, "ARMSX3-main");
        startPump(api::processCompilationQueue, "ARMSX3-compile");
        instance = api;
        return api;
    }

    private static void startPump(Runnable pump, String name) {
        Thread thread = new Thread(pump, name);
        thread.setDaemon(true);
        thread.start();
    }

    static void installFirmware(Context context, ARMSX3 api, File pup,
                                BuiltinCoreManager.ProgressListener progress, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        CountDownLatch compiled = new CountDownLatch(1);
        FirmwareRepository.version = null;
        ProgressRepository.listener = (id, value, max, message) -> {
            if (id != 1) return true;
            boolean compiling = FirmwareRepository.version != null;
            if (compiling && value == 1 && max == 1) compiled.countDown();
            progress.onProgress(text(compiling ? R.string.ps3_compiling : R.string.ps3_installing),
                    max > 0 ? (int) (100.0 * value / max) : -1);
            return compiling || !cancelled.getAsBoolean();
        };
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(pup, ParcelFileDescriptor.MODE_READ_ONLY)) {
            if (!api.installFw(fd.getFd(), 1) || FirmwareRepository.version == null)
                throw new IOException(text(R.string.ps3_firmware_invalid));
            compiler = compiled;
            // The installer returns while the compiler still owns the VM. Its last 1/1 event
            // is sent only after vm::close. Serialize the next launch even if the picker closed.
            if (!compiled.await(30, TimeUnit.MINUTES))
                throw new IllegalStateException(text(R.string.ps3_compile_timeout));
            Files.write(new File(root(context), "firmware.ready").toPath(),
                    FirmwareRepository.version.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            if (compiler != compiled || compiled.getCount() == 0) ProgressRepository.listener = null;
            else ProgressRepository.listener = (id, value, max, message) -> {
                if (id == 1 && value == 1 && max == 1) compiled.countDown();
                return true;
            };
        }
    }

    private static int bit(int mask, int input, int output) {
        return (mask & input) == 0 ? 0 : output;
    }

    static int axis(float value) {
        return Math.max(0, Math.min(255, Math.round(128 + value * (value < 0 ? 128 : 127))));
    }

    static void input(ARMSX3 api, int mask, BuiltinInputBindings.Sticks s) {
        int one = bit(mask, BIT_SELECT, 1) | bit(mask, BIT_L3, 2) | bit(mask, BIT_R3, 4)
                | bit(mask, BIT_START, 8) | bit(mask, BIT_UP, 16) | bit(mask, BIT_RIGHT, 32)
                | bit(mask, BIT_DOWN, 64) | bit(mask, BIT_LEFT, 128);
        int two = bit(mask, BIT_L2, 1) | bit(mask, BIT_R2, 2) | bit(mask, BIT_L, 4) | bit(mask, BIT_R, 8)
                | bit(mask, BIT_X, 16) | bit(mask, BIT_A, 32) | bit(mask, BIT_B, 64) | bit(mask, BIT_Y, 128);
        api.overlayPadData(0, one, two, axis(s.leftX()), axis(s.leftY()), axis(s.rightX()), axis(s.rightY()));
    }
}
