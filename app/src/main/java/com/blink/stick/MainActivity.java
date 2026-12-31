package com.blink.stick;

import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

@SuppressWarnings({"MissingPermission", "deprecation"})
public class MainActivity extends Activity {
    static final String[] MODES = {"Solid", "Fade", "Breathe", "Strobe", "Rainbow", "Candle", "Sequence", "Music", "Off", "Party"};
    final Handler ui = new Handler(Looper.getMainLooper());
    final ArrayList<Integer> seq = new ArrayList<>(), favs = new ArrayList<>();
    final Random rnd = new Random();
    BluetoothLeScanner scanner;
    BluetoothGatt gatt;
    BluetoothGattCharacteristic target;
    SharedPreferences prefs;
    TextView status;
    View preview;
    LinearLayout favRow, seqRow;
    int color = Color.rgb(255, 20, 147), brightness = 100, speed = 50, mode = 0, last = -1;
    long lastSent, start;
    float flicker = 1;
    volatile float level;
    volatile boolean listening;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("s", 0);
        for (String s : prefs.getString("favs", "").split(",")) if (!s.isEmpty()) favs.add(Integer.parseInt(s));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 80, 40, 80);
        status = text(root, "Not connected");
        button(root, "Connect", this::connect);
        preview = new View(this);
        root.addView(preview, -1, 150);
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        slider(root, "Hue", 359, (int) hsv[0], v -> { hsv[0] = v; setColor(Color.HSVToColor(hsv)); });
        slider(root, "Saturation", 100, (int) (hsv[1] * 100), v -> { hsv[1] = v / 100f; setColor(Color.HSVToColor(hsv)); });
        slider(root, "Brightness", 100, brightness, v -> brightness = v);
        slider(root, "Speed", 100, speed, v -> speed = v);
        text(root, "Modes");
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        for (int i = 0; i < MODES.length; i++) {
            final int m = i;
            button(grid, MODES[i], () -> setMode(m));
        }
        root.addView(grid);
        text(root, "Favorites (tap to use, hold to delete)");
        favRow = row(root);
        button(root, "Save color", () -> { favs.add(color); save(); });
        text(root, "Sequence (used by Fade and Sequence)");
        seqRow = row(root);
        button(root, "Add color to sequence", () -> { seq.add(color); swatches(seqRow, seq); });
        button(root, "Clear sequence", () -> { seq.clear(); swatches(seqRow, seq); });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        setColor(color);
        swatches(favRow, favs);
        ui.post(tick);
    }

    TextView text(ViewGroup p, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(0, 24, 0, 8);
        p.addView(t);
        return t;
    }
    void button(ViewGroup p, String s, Runnable r) {
        Button x = new Button(this);
        x.setText(s);
        x.setOnClickListener(v -> r.run());
        p.addView(x);
    }
    interface IntSet { void set(int v); }
    void slider(ViewGroup p, String name, int max, int val, IntSet f) {
        text(p, name);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(val);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar a, int v, boolean user) { if (user) f.set(v); }
            public void onStartTrackingTouch(SeekBar a) {}
            public void onStopTrackingTouch(SeekBar a) {}
        });
        p.addView(s);
    }
    LinearLayout row(ViewGroup p) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        LinearLayout l = new LinearLayout(this);
        h.addView(l);
        p.addView(h);
        return l;
    }
    void swatches(LinearLayout r, ArrayList<Integer> list) {
        r.removeAllViews();
        for (int i = 0; i < list.size(); i++) {
            final int n = i;
            View v = new View(this);
            v.setBackgroundColor(list.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(120, 120);
            lp.setMargins(8, 8, 8, 8);
            v.setOnClickListener(x -> setColor(list.get(n)));
            v.setOnLongClickListener(x -> { list.remove(n); if (list == favs) save(); else swatches(r, list); return true; });
            r.addView(v, lp);
        }
    }
    void save() {
        StringBuilder s = new StringBuilder();
        for (int c : favs) s.append(c).append(',');
        prefs.edit().putString("favs", s.toString()).apply();
        swatches(favRow, favs);
    }
    void setColor(int c) { color = c; preview.setBackgroundColor(c); }

    void setMode(int m) {
        mode = m;
        start = SystemClock.uptimeMillis();
        listening = false;
        if (m != 7) return;
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 2);
            return;
        }
        listening = true;
        new Thread(() -> {
            int size = Math.max(2048, AudioRecord.getMinBufferSize(16000, 16, 2));
            AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            short[] buf = new short[640];
            float peak = 1000;
            rec.startRecording();
            while (listening) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) break;
                double sum = 0;
                for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
                float rms = (float) Math.sqrt(sum / n);
                peak = Math.max(1000, Math.max(rms, peak * 0.995f));
                level = rms / peak;
            }
            rec.release();
        }).start();
    }

    void connect() {
        String[] need = Build.VERSION.SDK_INT >= 31
            ? new String[]{"android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"}
            : new String[]{"android.permission.ACCESS_FINE_LOCATION"};
        for (String p : need) if (checkSelfPermission(p) != 0) { requestPermissions(need, 1); return; }
        BluetoothAdapter a = getSystemService(BluetoothManager.class).getAdapter();
        if (a == null || !a.isEnabled()) { status.setText("Turn Bluetooth on"); return; }
        stopScan();
        if (gatt != null) { gatt.close(); gatt = null; target = null; }
        scanner = a.getBluetoothLeScanner();
        status.setText("Searching...");
        scanner.startScan(found);
        ui.postDelayed(timeout, 15000);
    }
    final Runnable timeout = () -> { stopScan(); status.setText("Not found. Put stick in Bluetooth mode."); };
    void stopScan() {
        ui.removeCallbacks(timeout);
        if (scanner != null) scanner.stopScan(found);
        scanner = null;
    }
    final ScanCallback found = new ScanCallback() {
        @Override public void onScanResult(int t, ScanResult r) {
            String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
            if (scanner == null || n == null || !n.startsWith("BLACKPINK")) return;
            stopScan();
            status.setText("Connecting...");
            gatt = r.getDevice().connectGatt(MainActivity.this, false, link, BluetoothDevice.TRANSPORT_LE);
        }
    };
    final BluetoothGattCallback link = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int s, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) g.discoverServices();
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                g.close();
                ui.post(() -> { if (g == gatt) { target = null; status.setText("Disconnected"); } });
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int s) {
            BluetoothGattCharacteristic pick = null;
            for (BluetoothGattService sv : g.getServices())
                for (BluetoothGattCharacteristic c : sv.getCharacteristics())
                    if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                            && (pick == null || c.getInstanceId() == 0x1e)) pick = c;
            final BluetoothGattCharacteristic p = pick;
            ui.post(() -> { target = p; last = -1; status.setText(p == null ? "No control channel found" : "Connected"); });
        }
    };

    int scale(int c, float k) {
        return Color.rgb((int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }
    float avg;
    long lastBeat;
    int beat;
    // Changes color on each beat, at most about 3 times a second.
    int music() {
        float v = Math.min(1, level);
        long now = SystemClock.uptimeMillis();
        if (v > 0.3f && v > avg * 1.25f && now - lastBeat > 330) { beat++; lastBeat = now; }
        avg += (v - avg) * 0.08f;
        int c = Color.HSVToColor(new float[]{(beat * 137) % 360, 1, 1});
        return scale(c, 0.25f + 0.75f * v * v);
    }

    float hue;
    int style;
    long lastParty;
    // Random colors with a random fade, pop or glow. At most about 3 changes a second.
    int party() {
        long now = SystemClock.uptimeMillis();
        long step = 900 - speed * 5;
        if (now - lastParty >= step) {
            hue = (hue + 90 + rnd.nextInt(180)) % 360;
            style = rnd.nextInt(3);
            lastParty = now;
        }
        float f = Math.min(1, (now - lastParty) / (float) step);
        float k = style == 0 ? 1 : style == 1 ? 1 - 0.7f * f : 0.4f + 0.6f * f;
        return scale(Color.HSVToColor(new float[]{hue, 1, 1}), k);
    }

    int frame() {
        double t = (SystemClock.uptimeMillis() - start) / 1000.0 * (0.2 + speed / 40.0);
        ArrayList<Integer> s = seq.size() > 1 ? seq : new ArrayList<>(Arrays.asList(color, Color.WHITE));
        int a = s.get((int) t % s.size()), b = s.get(((int) t + 1) % s.size());
        float f = (float) (t % 1);
        switch (mode) {
            case 1: return Color.rgb((int) (Color.red(a) * (1 - f) + Color.red(b) * f),
                    (int) (Color.green(a) * (1 - f) + Color.green(b) * f), (int) (Color.blue(a) * (1 - f) + Color.blue(b) * f));
            case 2: return scale(color, (float) (0.5 - 0.5 * Math.cos(t * Math.PI)));
            case 3: return (t * 2) % 1 < 0.5 ? color : Color.BLACK;
            case 4: return Color.HSVToColor(new float[]{(float) (t * 90 % 360), 1, 1});
            case 5: flicker += (0.3f + rnd.nextFloat() * 0.7f - flicker) * 0.25f;
                    return scale(Color.rgb(255, 110, 10), flicker);
            case 6: return a;
            case 7: return music();
            case 8: return Color.BLACK;
            case 9: return party();
            default: return color;
        }
    }
    // Photosensitivity: Strobe tops out at about 5 flashes a second.
    final Runnable tick = new Runnable() {
        public void run() {
            ui.postDelayed(this, 40);
            if (gatt == null || target == null) return;
            int c = scale(frame(), brightness / 100f) & 0xffffff;
            long now = SystemClock.uptimeMillis();
            if (c == last && now - lastSent < 1000) return;
            byte[] p = {1, (byte) 0xff, 0, (byte) (c >> 16), (byte) (c >> 8), (byte) c, 0, 0, 0};
            for (int i = 0; i < 8; i++) p[8] += p[i];
            target.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            target.setValue(p);
            if (gatt.writeCharacteristic(target)) { last = c; lastSent = now; }
        }
    };

    @Override protected void onDestroy() {
        super.onDestroy();
        listening = false;
        stopScan();
        ui.removeCallbacksAndMessages(null);
        if (gatt != null) gatt.close();
    }
}
