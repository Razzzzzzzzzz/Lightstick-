package com.blink.stick;

import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.SharedPreferences;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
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
        getWindow().setStatusBarColor(0xff0b0710);
        getWindow().setNavigationBarColor(0xff0b0710);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(32));
        TextView title = text(root, "MY LIGHTSTICK");
        title.setTextSize(24);
        title.setTextColor(0xffff5fb2);
        title.setLetterSpacing(0.2f);
        title.setGravity(Gravity.CENTER);
        status = text(root, "Not connected");
        status.setGravity(Gravity.CENTER);
        preview = new Orb(this);
        root.addView(preview, -1, dp(260));
        button(root, "Connect", this::connect).setBackground(pill(0xffff2d8d, 0xffa135ff));

        LinearLayout modes = card(root, "Modes");
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        Button[] btns = new Button[MODES.length];
        for (int i = 0; i < MODES.length; i++) {
            final int m = i;
            btns[i] = button(grid, MODES[i], () -> {
                setMode(m);
                for (Button x : btns) x.setBackground(pill(0xff2a2035, 0xff2a2035));
                btns[m].setBackground(pill(0xffff2d8d, 0xffa135ff));
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            btns[i].setLayoutParams(lp);
        }
        modes.addView(grid);

        LinearLayout look = card(root, "Color and feel");
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        SeekBar h = slider(look, "Hue", 359, (int) hsv[0], v -> { hsv[0] = v; setColor(Color.HSVToColor(hsv)); });
        GradientDrawable rainbow = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xffff0000, 0xffffff00, 0xff00ff00, 0xff00ffff, 0xff0000ff, 0xffff00ff, 0xffff0000});
        rainbow.setCornerRadius(dp(4));
        rainbow.setSize(0, dp(8));
        h.setProgressDrawable(rainbow);
        h.setMinimumHeight(dp(32));
        slider(look, "Saturation", 100, (int) (hsv[1] * 100), v -> { hsv[1] = v / 100f; setColor(Color.HSVToColor(hsv)); });
        slider(look, "Brightness", 100, brightness, v -> brightness = v);
        slider(look, "Speed", 100, speed, v -> speed = v);

        LinearLayout fav = card(root, "Favorites  \u00b7  hold to delete");
        favRow = row(fav);
        button(fav, "Save color", () -> { favs.add(color); save(); });

        LinearLayout sq = card(root, "Sequence  \u00b7  for Fade and Sequence");
        seqRow = row(sq);
        button(sq, "Add color", () -> { seq.add(color); swatches(seqRow, seq); });
        button(sq, "Clear", () -> { seq.clear(); swatches(seqRow, seq); });

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff0b0710, 0xff1c0a22}));
        scroll.addView(root);
        setContentView(scroll);
        setColor(color);
        swatches(favRow, favs);
        ui.post(tick);
    }

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    GradientDrawable pill(int a, int b) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{a, b});
        g.setCornerRadius(dp(24));
        return g;
    }
    LinearLayout card(ViewGroup p, String name) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(16));
        c.setBackground(pill(0xff171020, 0xff171020));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        p.addView(c, lp);
        text(c, name).setTextColor(0xffffffff);
        return c;
    }
    TextView text(ViewGroup p, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xffb9aec4);
        t.setPadding(0, dp(8), 0, dp(8));
        p.addView(t);
        return t;
    }
    Button button(ViewGroup p, String s, Runnable r) {
        Button x = new Button(this);
        x.setText(s);
        x.setAllCaps(false);
        x.setTextColor(0xffffffff);
        x.setStateListAnimator(null);
        x.setBackground(pill(0xff2a2035, 0xff2a2035));
        x.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(8);
        p.addView(x, lp);
        return x;
    }
    interface IntSet { void set(int v); }
    SeekBar slider(ViewGroup p, String name, int max, int val, IntSet f) {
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
        return s;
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
            v.setBackground(pill(list.get(i), list.get(i)));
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
    void setColor(int c) { color = c; }

    int live;
    // Glowing orb with rings and bars that follow the live color.
    class Orb extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Orb(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f, y = getHeight() * 0.45f, r = getHeight() * 0.22f;
            double t = SystemClock.uptimeMillis() / 1000.0;
            int rgb = live & 0xffffff;
            paint.setShader(new RadialGradient(x, y, r * 2, 0xff000000 | rgb, rgb, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, r * 2, paint);
            paint.setShader(null);
            paint.setColor(0xff000000 | rgb);
            canvas.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            for (int i = 0; i < 2; i++) {
                float f = (float) ((t * 0.4 + i * 0.5) % 1);
                paint.setColor(((int) (140 * (1 - f)) << 24) | rgb);
                canvas.drawCircle(x, y, r + f * r, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xcc000000 | rgb);
            float w = getWidth() / 24f;
            for (int i = 0; i < 24; i++) {
                double amp = mode == 7 ? Math.min(1, level) : 0.35;
                float bar = (float) (dp(4) + dp(36) * amp * Math.abs(Math.sin(t * 3 + i * 0.7)));
                canvas.drawRoundRect(i * w + w * 0.2f, getHeight() - bar, i * w + w * 0.8f, getHeight(), w, w, paint);
            }
        }
    }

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
            BluetoothGattService bs = g.getService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"));
            BluetoothGattCharacteristic bat = bs == null ? null : bs.getCharacteristic(UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"));
            boolean reading = bat != null && g.readCharacteristic(bat);
            String note = reading ? "reading battery" : "battery not reported";
            ui.post(() -> { target = p; last = -1; status.setText(p == null ? "No control channel found" : "Connected \u00b7 " + note); });
        }
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int s) {
            byte[] v = c.getValue();
            String note = s == BluetoothGatt.GATT_SUCCESS && v != null && v.length > 0 ? "Battery " + (v[0] & 255) + "%" : "battery not reported";
            ui.post(() -> status.setText("Connected \u00b7 " + note));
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
            int c = scale(frame(), brightness / 100f) & 0xffffff;
            live = c;
            preview.invalidate();
            if (gatt == null || target == null) return;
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
