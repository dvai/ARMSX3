package com.savedeck.app.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.armsx3.core.ARMSX3;
import com.savedeck.app.R;
import com.savedeck.app.SaveDeckApplication;
import com.savedeck.app.data.AppLanguage;
import com.savedeck.app.emulator.RetroArchCoreCatalog;
import com.savedeck.app.overlay.BuiltinOverlayConnection;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

import static com.savedeck.app.SaveDeckApplication.text;
import static com.savedeck.app.player.BuiltinPlayerActivity.*;
import static com.savedeck.app.player.SavePlayerNative.BIT_A;
import static com.savedeck.app.player.SavePlayerNative.BIT_B;

/** ARMSX3 owns Vulkan, audio and the game loop. Only its JNI bridge may attach to this surface. */
public final class Armsx3PlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int PICK_FIRMWARE = 31;
    private static final String RESOLUTION_SCALE = "Video@@Resolution Scale";
    private static final List<String> SCALE_PERCENT = List.of("100", "150", "200", "300", "400");
    private int resolutionIndex;
    private final BuiltinInputBindings.Input input = new BuiltinInputBindings.Input();
    private BuiltinPlayerPrefs prefs;
    private BuiltinLoadingView loading;
    private BuiltinOverlayConnection overlay;
    private SurfaceView screen;
    private VirtualGamepadView controls;
    private ARMSX3 engine;
    private volatile boolean closing, resumed, attached, menu;
    private boolean playing;
    private int touch;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().hasExtra(EXTRA_APP_LANGUAGE))
            SaveDeckApplication.applyLanguage(AppLanguage.fromStoredValue(extra(EXTRA_APP_LANGUAGE)));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = new BuiltinPlayerPrefs(this, "PS3", "armsx3", extra(EXTRA_ROM_STEM));
        input.configure(prefs);
        FrameLayout layout = new FrameLayout(this);
        screen = new SurfaceView(this);
        screen.getHolder().addCallback(this);
        layout.addView(screen);
        controls = new VirtualGamepadView(this, new VirtualGamepadView.Listener() {
            @Override public void onTouchMaskChanged(int mask) { touch = mask; pushInput(); }
            @Override public void onMenuTapped() { showMenu(); }
        });
        controls.setConfig(prefs.loadVirtualGamepadConfig(portrait()));
        controls.setButtonsVisible(prefs.touchMode() != 2);
        controls.setVisibility(View.GONE);
        layout.addView(controls);
        loading = new BuiltinLoadingView(this, extra(EXTRA_TITLE), "PS3", "ARMSX3", this::closePlayer);
        layout.addView(loading);
        setContentView(layout);
        overlay = new BuiltinOverlayConnection(this, this::closePlayer, (image, enabled, variant, action) -> {},
                (id, version, original, result) -> result.accept(text(R.string.ps3_native_video)));
        start(null);
    }

    private String extra(String key) {
        String value = getIntent().getStringExtra(key);
        return value == null ? "" : value;
    }

    private boolean portrait() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        controls.setConfig(prefs.loadVirtualGamepadConfig(portrait()));
    }

    private void start(Uri firmware) {
        loading.resetToLoading(text(R.string.ui_loading_core));
        Armsx3Runtime.WORKER.execute(() -> {
            try {
                String filename = extra(EXTRA_ROM_FILENAME);
                if (!RetroArchCoreCatalog.isPs3Image(filename))
                    throw new IOException(text(R.string.loc_core_armsx3_requirements));
                File core = BuiltinCoreManager.ensureCoreReady(this, RetroArchCoreCatalog.ARMSX3, this::progress);
                if (closing) return;
                boolean needsFirmware = !Armsx3Runtime.firmwareReady(this);
                Uri source = firmware;
                if (needsFirmware && source == null) {
                    File existing = pup();
                    if (!existing.isFile() || !existing.canRead()) {
                        runOnUiThread(() -> showFirmware(false));
                        return;
                    }
                    source = Uri.fromFile(existing);
                }
                ARMSX3 api = Armsx3Runtime.open(this, core);
                if (needsFirmware) {
                    try {
                        install(api, source);
                    } catch (IOException failure) {
                        runOnUiThread(() -> showFirmware(true));
                        return;
                    }
                }
                if (!closing) play(api, filename);
            } catch (Exception | LinkageError failure) {
                android.util.Log.e("SavePlayer", "ARMSX3", failure);
                runOnUiThread(() -> {
                    if (closing) return;
                    playing = false;
                    controls.setVisibility(View.GONE);
                    loading.setVisibility(View.VISIBLE);
                    loading.showFailure(failure.getMessage() == null ? text(R.string.ps3_native_error) : failure.getMessage());
                    updateOverlay();
                });
            }
        });
    }

    private void progress(String phase, int percent) {
        if (!closing) runOnUiThread(() -> { if (!closing) loading.showProgress(phase, percent); });
    }

    private File pup() { return new File(BuiltinCoreManager.biosDir(this), "PS3UPDAT.PUP"); }

    private void showFirmware(boolean invalid) {
        if (closing) return;
        loading.showBiosRequired(text(R.string.ps3_firmware_title),
                text(invalid ? R.string.ps3_firmware_invalid : R.string.ps3_firmware_message),
                "PS3UPDAT.PUP", pup().getAbsolutePath(), text(R.string.ps3_firmware_pick),
                () -> {
                    Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*");
                    try { startActivityForResult(picker, PICK_FIRMWARE); }
                    catch (android.content.ActivityNotFoundException e) {
                        loading.showFailure(text(R.string.prompt_the_file_picker_is_unavailable_on_this_d));
                    }
                }, () -> {
                    File file = pup();
                    if (file.isFile()) start(Uri.fromFile(file));
                    else showFirmware(false);
                }, null);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_FIRMWARE && resultCode == RESULT_OK && data != null && data.getData() != null)
            start(data.getData());
    }

    private void install(ARMSX3 api, Uri uri) throws IOException, InterruptedException {
        progress(text(R.string.ps3_installing), -1);
        // A document provider may return a pipe. The upstream installer requires a seekable fd.
        File temp = File.createTempFile("firmware-", ".pup", getCacheDir());
        try {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(temp)) {
                if (in == null) throw new IOException();
                byte[] buffer = new byte[128 * 1024];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (closing) return;
                    if (out.getChannel().position() + n > 512L * 1024 * 1024) throw new IOException();
                    out.write(buffer, 0, n);
                }
            }
            Armsx3Runtime.installFirmware(this, api, temp, this::progress, () -> closing);
        } finally {
            temp.delete();
        }
    }

    private void play(ARMSX3 api, String name) throws Exception {
        String path = extra(EXTRA_ROM_PATH);
        String lower = name.toLowerCase(Locale.ROOT);
        File direct = new File(path);
        if ((lower.endsWith(".m3u") || lower.endsWith("eboot.bin"))
                && (!direct.isFile() || !direct.canRead()))
            throw new IOException(text(R.string.ps3_path_required));
        progress(text(R.string.prompt_reading_game_files), -1);
        try (BuiltinCoreManager.PreparedRom game = BuiltinCoreManager.stageRomForCore(this, path,
                extra(EXTRA_ROM_URI), name, "PS3", RetroArchCoreCatalog.ARMSX3,
                "iso|chd|m3u|bin", true, this::progress, () -> closing)) {
            if (closing) return;
            runOnUiThread(() -> {
                if (closing) return;
                engine = api;
                SurfaceHolder holder = screen.getHolder();
                if (holder.getSurface().isValid()) attach(holder);
            });
            long waiting = 0;
            while (!closing && (!attached || !resumed)) {
                Thread.sleep(50);
                if (resumed && (waiting += 50) > 30000) throw new IOException(text(R.string.ps3_native_error));
            }
            if (closing) return;
            progress(text(R.string.ps3_booting), -1);
            // Keep PS3 writes in this process's own preferences. The libretro player runs in :player.
            String scale = getPreferences(MODE_PRIVATE).getString(RESOLUTION_SCALE, "");
            boolean requested = SCALE_PERCENT.contains(scale);
            boolean accepted = !requested || api.settingsSet(RESOLUTION_SCALE, scale);
            long before = api.getPresentedFrames();
            api.takeGameError();
            try {
                int result = api.boot(game.file.getAbsolutePath());
                // AlreadyAdded (15) is also successful when the game is listed in games.yml.
                if (result != 0 && result != 15) throw new IOException(text(R.string.ps3_boot_failed, result));
                boolean started = false, visible = false, suspended = false, background = false;
                long deadline = SystemClock.elapsedRealtime() + 30000;
                while (!closing) {
                    String error = api.takeGameError();
                    if (error != null && !error.isEmpty()) throw new IOException(error.split("\\n", 2)[0]);
                    int state = api.getState();
                    if (state == 5) throw new IOException(text(R.string.ps3_frozen));
                    if (state == 0) {
                        if (started) break;
                        if (SystemClock.elapsedRealtime() > deadline) throw new IOException(text(R.string.ps3_native_error));
                    } else started = true;
                    if (!visible && api.getPresentedFrames() > before) {
                        visible = true;
                        com.savedeck.app.storage.Ps3TitleId.remember(this, extra(EXTRA_ROM_URI), api.getTitleId());
                        String active = readResolution(api);
                        runOnUiThread(() -> {
                            if (closing) return;
                            resolutionIndex = SCALE_PERCENT.indexOf(active);
                            if (!accepted || (requested && !active.isEmpty() && !scale.equals(active))) {
                                getPreferences(MODE_PRIVATE).edit().remove(RESOLUTION_SCALE).apply();
                                Toast.makeText(this, text(R.string.ps3_resolution_failed), Toast.LENGTH_LONG).show();
                            }
                            showGame();
                        });
                    }
                    if (background != !resumed) {
                        background = !resumed;
                        api.setAppBackgrounded(background);
                    }
                    boolean pause = background || menu || !attached;
                    if (pause && !suspended && state == 3) {
                        api.pause();
                        suspended = true;
                    } else if (!pause && suspended) {
                        api.resume();
                        suspended = false;
                    }
                    Thread.sleep(100);
                }
                runOnUiThread(this::closePlayer);
            } finally {
                api.setAppBackgrounded(false);
                api.kill();
            }
        }
    }

    private static String readResolution(ARMSX3 api) {
        String json = api.settingsGet(RESOLUTION_SCALE);
        if (json == null || json.isEmpty()) return "";
        try {
            return new JSONObject(json).optString("value");
        } catch (JSONException invalid) {
            return "";
        }
    }

    private void showGame() {
        if (closing) return;
        playing = true;
        loading.setVisibility(View.GONE);
        controls.setVisibility(View.VISIBLE);
        pushInput();
        updateOverlay();
    }

    private void attach(SurfaceHolder holder) {
        if (engine == null || closing || !holder.getSurface().isValid()) return;
        engine.surfaceSizeChanged(holder.getSurfaceFrame().width(), holder.getSurfaceFrame().height());
        attached = engine.surfaceEvent(holder.getSurface(), attached ? 1 : 0);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { attach(holder); }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { attach(holder); }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (attached) engine.surfaceEvent(holder.getSurface(), 2);
        attached = false;
    }

    private void updateOverlay() {
        overlay.update(playing && resumed && !closing, menu);
    }

    private void pushInput() {
        if (!playing || closing) return;
        int mask = input.mask | input.turboMask | touch;
        if (prefs.swapAB()) mask = (mask & ~(BIT_A | BIT_B))
                | ((mask & BIT_A) != 0 ? BIT_B : 0) | ((mask & BIT_B) != 0 ? BIT_A : 0);
        Armsx3Runtime.input(engine, mask, input.gameSticks.withVirtualCirclePad(touch));
        controls.setExternalHighlightMask(mask);
    }

    private void shortcut(BuiltinInputBindings.Shortcut shortcut) {
        if (shortcut == BuiltinInputBindings.Shortcut.MENU) showMenu();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (!playing || menu) return super.dispatchKeyEvent(event);
        if (BuiltinInputBindings.isPauseMenuKey(event) || event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) showMenu();
            return true;
        }
        if (input.key(event.getDeviceId(), event.getKeyCode(), event.getAction() == KeyEvent.ACTION_DOWN, this::shortcut)) {
            if (prefs.touchMode() == 0) controls.setButtonsVisible(false);
            pushInput();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if (playing && !menu && event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            input.motion(event, this::shortcut);
            pushInput();
            return true;
        }
        return super.onGenericMotionEvent(event);
    }

    private void clearPad() {
        input.clear();
        touch = 0;
        pushInput();
    }

    private void showMenu() {
        if (!playing || menu || closing) return;
        menu = true;
        clearPad();
        updateOverlay();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("ARMSX3 · " + text(R.string.loc_player_render_resolution))
                .setSingleChoiceItems(new String[]{"1×", "1.5×", "2×", "3×", "4×"}, resolutionIndex, (d, which) -> {
                    if (which == resolutionIndex) return;
                    resolutionIndex = which;
                    getPreferences(MODE_PRIVATE).edit().putString(RESOLUTION_SCALE, SCALE_PERCENT.get(which)).apply();
                    Toast.makeText(this, text(R.string.loc_player_render_resolution_restart), Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton(text(R.string.ui_resume_game), null)
                .setNegativeButton(text(R.string.ui_quit_action), (d, which) -> closePlayer()).create();
        dialog.setOnDismissListener(d -> { menu = false; updateOverlay(); });
        dialog.show();
    }

    @Override public void onBackPressed() {
        if (playing) showMenu();
        else closePlayer();
    }

    @Override protected void onPause() {
        resumed = false;
        clearPad();
        updateOverlay();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        resumed = true;
        updateOverlay();
    }

    private void closePlayer() {
        if (closing) return;
        closing = true;
        clearPad();
        if (!playing) {
            finish();
            return;
        }
        // The main process starts post-game sync when this Activity returns. Let kill()
        // flush the virtual HDD and release the game files before notifying it.
        controls.setVisibility(View.GONE);
        loading.setVisibility(View.VISIBLE);
        loading.resetToLoading(text(R.string.ps3_closing));
        Armsx3Runtime.WORKER.execute(() -> runOnUiThread(() -> {
            if (!isDestroyed() && !isFinishing()) finish();
        }));
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closing = true;
        setIntent(intent);
        recreate();
    }

    @Override protected void onDestroy() {
        closing = true;
        if (attached) surfaceDestroyed(screen.getHolder());
        overlay.close(isFinishing());
        super.onDestroy();
    }
}
