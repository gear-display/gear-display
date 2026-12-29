package app.geardisplay;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The whole app: one big gear number, a settings dialog and the trainer chooser. */
public class MainActivity extends Activity implements TrainerLink.Listener {
    private static final long SCAN_MS = 20_000;
    /** A break shorter than this is the same ride, so a mode picked for the ride still stands. */
    private static final long SAME_RIDE_MS = 30 * 60_000;
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xFFA3A3A3, YELLOW = 0xFFFFEB3B, ORANGE = 0xFFFF9100, RED = 0xFFFF3B30;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private BluetoothAdapter bluetooth;
    private TrainerLink link;
    private boolean started, fullScreen, pendingAll;

    private GearView gearView;
    private TextView status, mode, limit, message;
    private View startPanel;
    private Button showAll, full;
    private Gear gear;
    private boolean live, demo;
    private SoundPool sounds;
    private int easierSound, harderSound, limitSound, playing;

    private AlertDialog modePrompt;
    private boolean firstReport;    // the next gear report is the first since connecting
    private int rideStep;           // step size the rider picked for this ride, or 0
    private long lostAt;            // when the trainer was last connected
    private int wantedStep;         // step size sent to the trainer and not yet confirmed, or 0
    private final Runnable stepTimeout = this::stepNotConfirmed;

    private AlertDialog picker;
    private ScanCallback scan;
    private final Runnable stopScan = this::stopScan;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        prefs = getSharedPreferences("trainer", MODE_PRIVATE);
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        bluetooth = manager == null ? null : manager.getAdapter();
        // Plays over other apps' audio without interrupting it.
        sounds = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        easierSound = sounds.load(this, R.raw.shift, 1);
        harderSound = sounds.load(this, R.raw.harder, 1);
        limitSound = sounds.load(this, R.raw.limit, 1);
        buildScreen();
        render();
    }

    @Override
    protected void onDestroy() {
        sounds.release();
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        connectSaved();
    }

    /** Let go of the trainer when the app is not on screen, so other apps can use it. */
    @Override
    protected void onStop() {
        started = false;
        closePicker();
        closeLink();
        super.onStop();
    }

    // ---------- Screen ----------

    private void buildScreen() {
        status = text(18, DIM);
        status.setText("Not connected");
        mode = text(18, DIM);
        mode.setGravity(Gravity.END);
        limit = text(20, WHITE);
        limit.setGravity(Gravity.CENTER);
        limit.setTypeface(Typeface.DEFAULT_BOLD);
        full = button("Full screen", v -> setFullScreen(!fullScreen));

        message = text(18, WHITE);
        message.setGravity(Gravity.CENTER);
        message.setText("Close any other trainer app on this phone, wake the trainer by pedalling, then connect.");
        message.setPadding(0, 0, 0, dp(16));
        showAll = button("Show all Bluetooth devices", v -> chooseTrainer(true));
        showAll.setVisibility(View.GONE);
        LinearLayout start = new LinearLayout(this);
        start.setOrientation(LinearLayout.VERTICAL);
        start.setGravity(Gravity.CENTER);
        start.setPadding(dp(24), dp(8), dp(24), dp(8));
        start.addView(message);
        start.addView(button("Connect trainer", v -> chooseTrainer(false)));
        start.addView(showAll);
        start.addView(button("Try the demo", v -> startDemo()));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF000000);
        scroll.addView(start);
        startPanel = scroll;

        gearView = new GearView(this);
        gearView.setOnTouchListener((v, e) -> {
            if (demo && e.getAction() == MotionEvent.ACTION_DOWN) demoShift(e.getX() > v.getWidth() / 2f ? 1 : -1);
            return demo;
        });
        FrameLayout middle = new FrameLayout(this);
        middle.addView(gearView);
        middle.addView(startPanel);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.addView(row(status, mode));
        root.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(row(full, limit, button("Settings", v -> showSettings())));
        // Android 15 draws behind the system bars, so keep clear of them.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            }
            return insets;
        });
        setContentView(root);
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private Button button(String label, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setMinHeight(dp(52));
        b.setOnClickListener(action);
        return b;
    }

    /** Buttons keep their own width; text shares what is left. */
    private LinearLayout row(View... views) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(4), dp(12), dp(4));
        for (View v : views) {
            boolean fixed = v instanceof Button;
            row.addView(v, new LinearLayout.LayoutParams(fixed ? -2 : 0, -2, fixed ? 0 : 1));
        }
        return row;
    }

    private void setFullScreen(boolean on) {
        fullScreen = on;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (on) c.hide(WindowInsets.Type.systemBars()); else c.show(WindowInsets.Type.systemBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(on
                    ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    : 0);
        }
        full.setText(on ? "Exit full screen" : "Full screen");
    }

    // ---------- Gear ----------

    private int[] limits(int step) {
        int[] d = Gear.defaultLimits(step);
        return d == null ? null : new int[]{prefs.getInt("min" + step, d[0]), prefs.getInt("max" + step, d[1])};
    }

    private void saveLimits(int step, int min, int max) {
        prefs.edit().putInt("min" + step, min).putInt("max" + step, max).apply();
    }

    /** -1 at the easiest gear, 1 at the hardest, otherwise 0. */
    private int end(Gear g) {
        int[] l = limits(g.step);
        return l == null ? 0 : g.number <= l[0] ? -1 : g.number >= l[1] ? 1 : 0;
    }

    private void showGear(Gear next) {
        Gear previous = gear;
        gear = next;
        live = true;
        int[] l = limits(next.step);
        // The trainer is the authority: a gear beyond a stored limit means the limit was wrong.
        if (l != null && (next.number < l[0] || next.number > l[1])) {
            l = new int[]{Math.min(l[0], next.number), Math.max(l[1], next.number)};
            saveLimits(next.step, l[0], l[1]);
        }
        render();
        boolean changed = previous != null && (previous.number != next.number || previous.step != next.step);
        if (!changed) return;
        signal(end(next) != 0, next.number > previous.number);
    }

    /** A short buzz and the shift sound for a shift, a double buzz and a ding at a limit. */
    private void signal(boolean atLimit, boolean harder) {
        if (prefs.getBoolean(atLimit ? "vibrate" : "vibrateShift", true)) buzz(atLimit);
        if (prefs.getBoolean(atLimit ? "ding" : "sound", true)) {
            sounds.stop(playing);   // a quick run of shifts ends in one clean sound
            playing = sounds.play(atLimit ? limitSound : harder ? harderSound : easierSound, 1, 1, 1, 0, 1);
        }
    }

    /**
     * Full strength, and marked as an alert: Android may treat an unmarked vibration as touch feedback, which many
     * phones have switched off.
     */
    private void buzz(boolean atLimit) {
        Vibrator vibrator = getSystemService(Vibrator.class);
        if (vibrator == null) return;
        VibrationEffect effect = atLimit
                ? VibrationEffect.createWaveform(new long[]{0, 200, 90, 200}, new int[]{0, 255, 0, 255}, -1)
                : VibrationEffect.createOneShot(100, 255);
        vibrator.vibrate(effect, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
    }

    private void render() {
        if (gear == null) {
            gearView.show("", WHITE, true);
            mode.setText("");
            limit.setText("");
            return;
        }
        int[] l = limits(gear.step);
        boolean one = prefs.getBoolean("fromOne", true);
        boolean low = end(gear) < 0, high = end(gear) > 0;
        int left = l == null ? Integer.MAX_VALUE : Gear.gearsLeft(gear.number, l);
        int color = left == 0 ? RED : left <= 2 ? ORANGE : left <= 4 ? YELLOW : WHITE;
        limit.setText(low ? "LOWEST" : high ? "HIGHEST" : "");
        limit.setTextColor(color);
        mode.setText(gear.step + "% steps" + (l == null ? "" : " \u00b7 " + (l[1] - l[0] + 1) + " gears"));
        String label = Gear.label(gear.number, l, one);
        if (l == null) gearView.show(label, color, !live);
        else gearView.show(label, color, !live, Gear.label(l[0], l, one), Gear.label(l[1], l, one));
    }

    private void lostContact(String text) {
        if (live) lostAt = SystemClock.elapsedRealtime();
        live = false;
        status.setText(text);
        render();
    }

    private void fail(String text) {
        lostContact("Not connected");
        message.setText(text);
        showAll.setVisibility(View.VISIBLE);
        startPanel.setVisibility(View.VISIBLE);
    }

    private void startDemo() {
        demo = true;
        startPanel.setVisibility(View.GONE);
        status.setText("Demo: tap sides");
        showGear(new Gear(12, 0));
    }

    private void demoShift(int by) {
        int[] l = limits(gear.step);
        showGear(new Gear(gear.step, Math.max(l[0], Math.min(l[1], gear.number + by))));
    }

    // ---------- Step size (5, 8 or 12%) ----------

    private void confirmStep(int step) {
        new AlertDialog.Builder(this).setTitle("Change to " + step + "% steps?")
                .setMessage("This changes the trainer itself, so the resistance may jump. Stop pedalling first.")
                .setPositiveButton("Change", (d, w) -> changeStep(step))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void changeStep(int step) {
        if (demo) { showGear(new Gear(step, 0)); return; }
        if (link == null || !link.setStep(step)) { toast("Not sent. Check the trainer is connected and try again."); return; }
        wantedStep = step;
        main.removeCallbacks(stepTimeout);
        main.postDelayed(stepTimeout, 4000);
    }

    private void stepNotConfirmed() {
        if (wantedStep == 0) return;
        wantedStep = 0;
        toast("The trainer did not confirm the change." + (gear == null ? "" : " It last reported " + gear.step + "%."));
    }

    /** Called for every report from the trainer: confirms a change, or notices a forgotten mode. */
    private void checkStep(int step) {
        boolean first = firstReport;
        firstReport = false;
        if (step == wantedStep) {
            wantedStep = 0;
            main.removeCallbacks(stepTimeout);
            rideStep = step;
            toast("Trainer set to " + step + "% steps");
            return;
        }
        int usual = prefs.getInt("usualStep", 0);   // the normal mode chosen in Settings
        boolean sameRide = step == rideStep && SystemClock.elapsedRealtime() - lostAt < SAME_RIDE_MS;
        if (!first || sameRide || usual == 0 || usual == step || (modePrompt != null && modePrompt.isShowing())) return;
        modePrompt = new AlertDialog.Builder(this).setTitle("Trainer is on " + step + "%, not " + usual + "%")
                .setMessage("Switch to your normal " + usual + "%? The resistance may jump, so stop pedalling first.")
                .setPositiveButton("Switch to " + usual + "%", (d, w) -> changeStep(usual))
                .setNegativeButton("Keep " + step + "%", (d, w) -> rideStep = step)
                .show();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    // ---------- Settings ----------

    private void showSettings() {
        CheckBox one = new CheckBox(this), vibrateShift = new CheckBox(this),
                vibrate = new CheckBox(this), sound = new CheckBox(this), ding = new CheckBox(this);
        one.setText("Number gears from 1");
        one.setChecked(prefs.getBoolean("fromOne", true));
        vibrateShift.setText("Vibrate on every shift");
        vibrateShift.setChecked(prefs.getBoolean("vibrateShift", true));
        sound.setText("Sound on every shift");
        sound.setChecked(prefs.getBoolean("sound", true));
        ding.setText("Ding at the limits");
        ding.setChecked(prefs.getBoolean("ding", true));
        vibrate.setText("Vibrate at the limits");
        vibrate.setChecked(prefs.getBoolean("vibrate", true));
        // Ticking a box plays its buzz, so it can be checked without the trainer.
        vibrateShift.setOnClickListener(v -> { if (vibrateShift.isChecked()) buzz(false); });
        vibrate.setOnClickListener(v -> { if (vibrate.isChecked()) buzz(true); });
        Vibrator vibrator = getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) {
            vibrateShift.setText("Vibrate on every shift (not on this phone)");
            vibrate.setText("Vibrate at the limits (not on this phone)");
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), 0);
        AlertDialog[] dialog = new AlertDialog[1];
        if (gear != null && live) {
            TextView title = text(18, WHITE);
            title.setText("Change mode now (on " + gear.step + "%)");
            box.addView(title);
            LinearLayout modes = new LinearLayout(this);
            for (int s : new int[]{5, 8, 12}) {
                Button b = button(s + "%", v -> {
                    dialog[0].getButton(AlertDialog.BUTTON_POSITIVE).performClick();   // save and close
                    confirmStep(s);
                });
                b.setEnabled(s != gear.step);
                modes.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
            }
            box.addView(modes);
        }
        TextView normalTitle = text(18, WHITE), normalNote = text(15, DIM);
        normalTitle.setText("Normal mode");
        normalNote.setText("If the trainer starts a ride in another mode, the app offers to switch to this one.");
        RadioGroup normal = new RadioGroup(this);
        normal.setOrientation(LinearLayout.HORIZONTAL);
        for (int s : new int[]{5, 8, 12}) {
            RadioButton b = new RadioButton(this);
            b.setId(s);
            b.setText(s + "%");
            b.setTextSize(18);
            b.setMinHeight(dp(52));
            normal.addView(b, new RadioGroup.LayoutParams(0, -2, 1));
        }
        int usual = prefs.getInt("usualStep", 0);
        if (usual != 0) normal.check(usual);
        box.addView(normalTitle);
        box.addView(normal);
        box.addView(normalNote);
        for (CheckBox c : new CheckBox[]{one, sound, ding, vibrateShift, vibrate}) {
            c.setTextSize(18);
            c.setMinHeight(dp(52));
            box.addView(c);
        }
        int step = gear == null ? 0 : gear.step;
        int[] l = limits(step);
        EditText min = number(l == null ? 0 : l[0]), max = number(l == null ? 0 : l[1]);
        if (l != null) {
            TextView a = text(18, WHITE), b = text(18, WHITE), note = text(15, DIM);
            a.setText("Lowest gear");
            b.setText("Highest gear");
            note.setText("For " + step + "% steps. "
                    + "Shift to each end and enter the gear where it stops.");
            box.addView(row(a, min));
            box.addView(row(b, max));
            box.addView(note);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialog[0] = new AlertDialog.Builder(this).setTitle("Settings").setView(scroll)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.edit().putInt("usualStep", Math.max(0, normal.getCheckedRadioButtonId()))
                            .putBoolean("fromOne", one.isChecked())
                            .putBoolean("vibrateShift", vibrateShift.isChecked())
                            .putBoolean("sound", sound.isChecked())
                            .putBoolean("ding", ding.isChecked())
                            .putBoolean("vibrate", vibrate.isChecked()).apply();
                    if (l != null) {
                        try {
                            int lo = Integer.parseInt(min.getText().toString());
                            int hi = Integer.parseInt(max.getText().toString());
                            if (lo < hi && lo >= -128 && hi <= 127) saveLimits(step, lo, hi);
                        } catch (NumberFormatException ignored) { /* keep the old limits */ }
                    }
                    render();
                })
                .setNeutralButton("Choose trainer", (d, w) -> chooseTrainer(false))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText number(int value) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(String.valueOf(value));
        e.setGravity(Gravity.CENTER);
        return e;
    }

    // ---------- Permissions ----------

    private String[] permissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean allowed() {
        for (String p : permissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (allowed()) chooseTrainer(pendingAll);
        else fail("Bluetooth permission is needed. Allow it in Android Settings > Apps > Gear Display.");
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (result == RESULT_OK) chooseTrainer(pendingAll);
        else fail("Turn Bluetooth on, then connect.");
    }

    // ---------- Choosing a trainer ----------

    private void connectSaved() {
        String address = prefs.getString("address", null);
        if (!started || demo || link != null || address == null || bluetooth == null
                || !allowed() || !bluetooth.isEnabled()) return;
        connect(bluetooth.getRemoteDevice(address));
    }

    private void chooseTrainer(boolean all) {
        pendingAll = all;
        if (bluetooth == null) { fail("This phone has no Bluetooth."); return; }
        if (!allowed()) { requestPermissions(permissions(), 1); return; }
        if (!bluetooth.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 2);
            return;
        }
        BluetoothLeScanner scanner = bluetooth.getBluetoothLeScanner();
        if (scanner == null || !started) return;
        closePicker();
        closeLink();
        if (demo) {
            demo = false;
            gear = null;
            lostContact("Not connected");
        }

        List<BluetoothDevice> found = new ArrayList<>();
        ArrayAdapter<String> names = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        picker = new AlertDialog.Builder(this)
                .setTitle("Looking for trainers\u2026")
                .setAdapter(names, (d, which) -> {
                    BluetoothDevice device = found.get(which);
                    prefs.edit().putString("address", device.getAddress()).apply();
                    connect(device);
                })
                .setNegativeButton("Cancel", (d, w) -> fail("No trainer chosen."))
                .setOnCancelListener(d -> fail("No trainer chosen."))
                .setOnDismissListener(d -> stopScan())
                .create();
        picker.show();

        scan = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult result) {
                if (scan != this || found.contains(result.getDevice())) return;
                ScanRecord record = result.getScanRecord();
                String name = record == null ? null : record.getDeviceName();
                if (name == null) name = result.getDevice().getName();
                if (!offer(name, record, all)) return;
                found.add(result.getDevice());
                names.add(name == null ? result.getDevice().getAddress() : name);
            }

            @Override
            public void onScanFailed(int error) {
                closePicker();
                fail("Bluetooth scan failed (" + error + "). Wait a moment and try again.");
            }
        };
        scanner.startScan(null,
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        main.postDelayed(stopScan, SCAN_MS);
    }

    /** Never offers the VS200: connecting to it could take it away from the trainer. */
    private static boolean offer(String name, ScanRecord record, boolean all) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("think vs")) return false;
        if (all || lower.startsWith("think")) return true;
        List<ParcelUuid> services = record == null ? null : record.getServiceUuids();
        return services != null && (services.contains(new ParcelUuid(TrainerLink.uuid(0x1826)))
                || services.contains(new ParcelUuid(TrainerLink.SERVICE)));
    }

    private void stopScan() {
        main.removeCallbacks(stopScan);
        if (scan == null) return;
        ScanCallback old = scan;
        scan = null;
        BluetoothLeScanner scanner = bluetooth.getBluetoothLeScanner();
        if (scanner != null && bluetooth.isEnabled()) scanner.stopScan(old);
        if (picker != null && picker.isShowing()) picker.setTitle("Choose your trainer");
    }

    private void closePicker() {
        stopScan();
        if (picker != null) picker.dismiss();
        picker = null;
    }

    // ---------- Trainer ----------

    private void connect(BluetoothDevice device) {
        closeLink();
        startPanel.setVisibility(View.GONE);
        status.setText("Connecting\u2026");
        link = new TrainerLink(this, device, main, this);
        link.open();
    }

    private void closeLink() {
        if (link == null) return;
        link.close();
        link = null;
        wantedStep = 0;
        main.removeCallbacks(stepTimeout);
        lostContact("Not connected");
    }

    @Override public void onConnected() { firstReport = true; status.setText("Connected"); }
    @Override public void onLost() { lostContact("Reconnecting\u2026"); }

    @Override
    public void onNoGearService() {
        closeLink();
        prefs.edit().remove("address").apply();
        fail("Connected, but this device does not report its gear. Check that you chose the trainer.");
    }

    @Override
    public void onFrame(byte[] frame) {
        Gear next = Gear.parse(frame);
        if (next == null) return;
        showGear(next);
        checkStep(next.step);
    }
}
