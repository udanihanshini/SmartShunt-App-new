package lk.kdu.smartshunt;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@SuppressLint("MissingPermission")   // permissions are checked in ensurePermissions()
public class MainActivity extends Activity {

    // ---------------- BLE UUIDs (same as firmware) ----------------
    static final UUID SVC_UUID  = UUID.fromString("12340000-5a5b-4c6d-9e8f-0a1b2c3d4e5f");
    static final UUID DATA_UUID = UUID.fromString("12340001-5a5b-4c6d-9e8f-0a1b2c3d4e5f");
    static final UUID CMD_UUID  = UUID.fromString("12340002-5a5b-4c6d-9e8f-0a1b2c3d4e5f");
    static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    static final float CMH2O_TO_MMHG = 0.7356f;
    static final int MAX_POINTS = 150;
    static final int MAX_LOG = 20000;
    static final int REQ_PERMS = 1, REQ_BT_ON = 2;

    static final String[] POSTURE = {"Supine", "Upright", "Left side", "Right side", "Prone", "?", "?", "Unknown"};
    static final String[] VALVE = {"Closed", "Open", "Moving…", "FAULT (stall)"};

    // ---------------- colours ----------------
    static final int BG = 0xFF0B1220, CARD = 0xFF111A2E, CARD2 = 0xFF18233B, TEXT = 0xFFE2E8F0,
            MUTED = 0xFF8B9AB3, LINE = 0xFF1F2B44, BRAND = 0xFF2DD4BF, ON_BRAND = 0xFF042F2E,
            OK = 0xFF22C55E, WARN = 0xFFF59E0B, BAD = 0xFFEF4444,
            C1 = 0xFF60A5FA, C2 = 0xFFC084FC, C3 = 0xFF2DD4BF, C4 = 0xFFFB923C;

    private final Handler ui = new Handler(Looper.getMainLooper());

    // ---------------- BLE state ----------------
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic cmdChr;
    private boolean scanning, connected, userDisconnect = true, gattBusy;
    private final ArrayDeque<byte[]> cmdQueue = new ArrayDeque<>();
    private String devName = "SmartShunt";

    // ---------------- stats ----------------
    private int lastSeq = -1, rxCount = 0, lost = 0, reconnects = 0, valveOpenCycles = 0, prevValve = -1;
    private int rssi = 0;
    private float rssiAvg = Float.NaN;
    private long linkStart = 0;
    private String lastAlarm = "";
    private boolean demo = false;
    private int demoSeq = 0, demoEnc = 0;
    private float demoT = 0;
    private boolean demoOpen = false;
    private final List<String> log = new ArrayList<>();

    // ---------------- settings ----------------
    private SharedPreferences prefs;
    private float h1, h2, icpLow, icpHigh, openDeg;

    // ---------------- views ----------------
    private TextView statusTv, alarmTv, icpTv, icpStateTv, normTv;
    private TextView valveStateTv, encTv, cprTv, revTv, angleTv, openPctTv, cyclesTv, modeTv;
    private TextView p1Tv, p2Tv, dpTv, p1RangeTv, p2RangeTv;
    private TextView pitchTv, rollTv, postureTv;
    private TextView flowTv, flowHTv;
    private TextView rssiTv, rssiAvgTv, lossTv, rxTv, uptimeTv, logTv, settingsMsg;
    private Button connectBtn, demoBtn, btnAuto, btnOpen, btnClose;
    private EditText eH1, eH2, eLow, eHigh, eOpen;
    private ValveGaugeView gauge;
    private TextView ovValve, ovValveSub, ovFlow, ovFlowSub, ovPost, ovPostSub, ovRssi, ovRssiSub;
    private final LinearLayout[] pages = new LinearLayout[4];
    private final TextView[] tabIcon = new TextView[4], tabLabel = new TextView[4];
    private ScrollView scroll;
    private LineChartView pChart, fChart, imuChart;

    // =================================================================
    //  Lifecycle
    // =================================================================
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF0F2A3D);
        getWindow().setNavigationBarColor(CARD);
        prefs = getSharedPreferences("shunt", MODE_PRIVATE);
        h1 = prefs.getFloat("h1", 0);
        h2 = prefs.getFloat("h2", 0);
        icpLow = prefs.getFloat("low", 5);
        icpHigh = prefs.getFloat("high", 15);
        openDeg = prefs.getFloat("openDeg", 90);

        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;

        setContentView(buildUi());
        updateRangeTexts();
        ui.postDelayed(tick1s, 1000);
    }

    @Override
    protected void onDestroy() {
        userDisconnect = true;
        stopAll();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // =================================================================
    //  UI construction (no XML – everything in code)
    // =================================================================
    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // ---- header ----
        LinearLayout bar = new LinearLayout(this);
        GradientDrawable hg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF0F2A3D, BG});
        bar.setBackground(hg);
        bar.setPadding(dp(18), dp(14), dp(14), dp(14));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = tv("Smart CSF Shunt", 19, TEXT, true);
        TextView sub = tv("ICP monitoring · valve control", 12, MUTED, false);
        statusTv = tv("● Disconnected", 12, MUTED, true);
        statusTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        statusTv.setBackground(pill(CARD2));
        titles.addView(title);
        titles.addView(sub);
        titles.addView(statusTv, lp(-2, -2, 0, dp(8), 0, 0));
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        connectBtn = button("Connect", true);
        connectBtn.setMinWidth(dp(110));
        connectBtn.setOnClickListener(v -> onConnectClicked());
        bar.addView(connectBtn);
        root.addView(bar);

        // ---- global alarm banner ----
        alarmTv = tv("", 14, 0xFFFCA5A5, true);
        alarmTv.setPadding(dp(14), dp(12), dp(14), dp(12));
        alarmTv.setBackground(round(0x33EF4444, BAD));
        alarmTv.setVisibility(View.GONE);
        root.addView(alarmTv, lp(-1, -2, dp(12), dp(4), dp(12), dp(4)));

        // ---- pages ----
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(12), dp(8), dp(12), dp(16));
        scroll.addView(holder);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < pages.length; i++) {
            pages[i] = new LinearLayout(this);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            holder.addView(pages[i]);
        }

        // ================= PAGE 0 : OVERVIEW =================
        LinearLayout ov = pages[0];
        LinearLayout hero = card(ov, null);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.addView(caption("ESTIMATED ICP · 3RD VENTRICLE"));
        LinearLayout big = new LinearLayout(this);
        big.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        icpTv = tv("--", 60, TEXT, true);
        icpTv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        big.addView(icpTv);
        big.addView(tv(" mmHg", 16, MUTED, false), lp(-2, -2, 0, 0, 0, dp(14)));
        hero.addView(big);
        LinearLayout hr = new LinearLayout(this);
        hr.setGravity(Gravity.CENTER);
        icpStateTv = tv("--", 12, TEXT, true);
        icpStateTv.setPadding(dp(12), dp(4), dp(12), dp(4));
        icpStateTv.setBackground(pill(CARD2));
        normTv = tv("", 13, MUTED, false);
        hr.addView(icpStateTv);
        hr.addView(normTv, lp(-2, -2, dp(10), 0, 0, 0));
        hero.addView(hr);

        TextView[][] k1 = kpiRow(ov, "VALVE", "FLOW");
        ovValve = k1[0][0]; ovValveSub = k1[0][1]; ovFlow = k1[1][0]; ovFlowSub = k1[1][1];
        TextView[][] k2 = kpiRow(ov, "POSTURE", "SIGNAL");
        ovPost = k2[0][0]; ovPostSub = k2[0][1]; ovRssi = k2[1][0]; ovRssiSub = k2[1][1];

        LinearLayout pcard = card(ov, "Pressure trend");
        pcard.addView(legend(new String[]{"P1", "P2", "ICP"}, new int[]{C1, C2, C3}));
        pChart = new LineChartView(this, MAX_POINTS, C1, C2, C3);
        pChart.setBand(icpLow, icpHigh);
        pcard.addView(pChart, lp(-1, dp(190), 0, dp(6), 0, 0));

        // ================= PAGE 1 : VALVE =================
        LinearLayout vp = pages[1];
        LinearLayout vc = card(vp, "Valve position");
        gauge = new ValveGaugeView(this);
        vc.addView(gauge);
        valveStateTv = tv("--", 22, TEXT, true);
        valveStateTv.setGravity(Gravity.CENTER);
        vc.addView(valveStateTv, lp(-1, -2, 0, dp(4), 0, 0));
        modeTv = tv("Mode: --", 13, MUTED, false);
        modeTv.setGravity(Gravity.CENTER);
        vc.addView(modeTv, lp(-1, -2, 0, 0, 0, dp(8)));

        LinearLayout ec = card(vp, "Motor encoder");
        TextView[] r1 = tiles(ec, "ENCODER COUNT", "COUNTS / REV (CPR)");
        encTv = r1[0]; cprTv = r1[1];
        TextView[] r2 = tiles(ec, "REVOLUTIONS", "SHAFT ANGLE");
        revTv = r2[0]; angleTv = r2[1];
        TextView[] r3 = tiles(ec, "VALVE OPENING", "OPEN CYCLES");
        openPctTv = r3[0]; cyclesTv = r3[1];

        LinearLayout cc = card(vp, "Control");
        LinearLayout seg = new LinearLayout(this);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        seg.setBackground(round(CARD2, 0));
        btnAuto = segButton("Auto");
        btnOpen = segButton("Open");
        btnClose = segButton("Close");
        btnAuto.setOnClickListener(v -> sendCommand(new byte[]{0x03}));
        btnOpen.setOnClickListener(v -> sendCommand(new byte[]{0x01}));
        btnClose.setOnClickListener(v -> sendCommand(new byte[]{0x02}));
        for (Button bt : new Button[]{btnAuto, btnOpen, btnClose})
            seg.addView(bt, new LinearLayout.LayoutParams(0, -2, 1));
        cc.addView(seg);
        Button btnHome = button("Home – zero encoder", false);
        btnHome.setOnClickListener(v -> sendCommand(new byte[]{0x04}));
        cc.addView(btnHome, lp(-1, -2, 0, dp(10), 0, 0));
        cc.addView(hint("Home sets the encoder count to 0 – use it only with the valve fully closed. Manual Open / Close is for the demo bench; Auto returns control to the closed loop."));

        // ================= PAGE 2 : SENSORS =================
        LinearLayout sp = pages[2];
        LinearLayout pc = card(sp, "Pressure sensors");
        TextView[] pr = tiles(pc, "SENSOR 1 · mmHg", "SENSOR 2 · mmHg");
        p1Tv = pr[0]; p2Tv = pr[1];
        TextView[] prr = tiles(pc, "S1 NORMAL RANGE", "S2 NORMAL RANGE");
        p1RangeTv = prr[0]; p2RangeTv = prr[1];
        p1RangeTv.setTextSize(16); p2RangeTv.setTextSize(16);
        dpTv = tv("ΔP (P1 − P2): --", 13, MUTED, false);
        pc.addView(dpTv, lp(-1, -2, 0, dp(6), 0, 0));

        LinearLayout ic = card(sp, "IMU angle");
        TextView[] ir = tiles(ic, "PITCH", "ROLL");
        pitchTv = ir[0]; rollTv = ir[1];
        postureTv = tv("Posture: --", 15, TEXT, true);
        ic.addView(postureTv, lp(-1, -2, 0, dp(8), 0, dp(6)));
        ic.addView(legend(new String[]{"Pitch", "Roll"}, new int[]{C1, C4}));
        imuChart = new LineChartView(this, MAX_POINTS, C1, C4);
        ic.addView(imuChart, lp(-1, dp(150), 0, dp(6), 0, 0));

        LinearLayout fc = card(sp, "Flow rate");
        TextView[] fr = tiles(fc, "µl / min", "ml / h");
        flowTv = fr[0]; flowHTv = fr[1];
        fChart = new LineChartView(this, MAX_POINTS, C4);
        fChart.setMinZero(true);
        fc.addView(fChart, lp(-1, dp(150), 0, dp(8), 0, 0));

        // ================= PAGE 3 : SYSTEM =================
        LinearLayout yp = pages[3];
        LinearLayout lc = card(yp, "BLE link quality");
        TextView[] lr = tiles(lc, "RSSI NOW · dBm", "RSSI AVERAGE");
        rssiTv = lr[0]; rssiAvgTv = lr[1];
        TextView[] lr2 = tiles(lc, "PACKET LOSS", "PACKETS RECEIVED");
        lossTv = lr2[0]; rxTv = lr2[1];
        uptimeTv = tv("Connected time: --", 13, MUTED, false);
        lc.addView(uptimeTv, lp(-1, -2, 0, dp(8), 0, 0));
        lc.addView(hint("For the through-skin test: compare RSSI and packet loss with and without the 3 mm skin layer and at different phone distances."));

        LinearLayout sc = card(yp, "Height compensation");
        sc.addView(hint("Vertical height from the 3rd ventricle to each pressure sensor, from the post-implant X-ray. Positive = sensor below the ventricle."));
        eH1 = num(sc, "Height to sensor 1 (cm)", h1);
        eH2 = num(sc, "Height to sensor 2 (cm)", h2);
        eLow = num(sc, "Normal ICP low (mmHg)", icpLow);
        eHigh = num(sc, "Normal ICP high (mmHg)", icpHigh);
        eOpen = num(sc, "Valve open angle (°)", openDeg);
        LinearLayout sb = new LinearLayout(this);
        Button save = button("Save", false);
        Button send = button("Send to implant", true);
        save.setOnClickListener(v -> saveSettings());
        send.setOnClickListener(v -> sendRanges());
        sb.addView(save, rowLp(1));
        sb.addView(send, rowLp(1.6f));
        sc.addView(sb, lp(-1, -2, 0, dp(12), 0, 0));
        settingsMsg = hint("");
        sc.addView(settingsMsg);

        LinearLayout gc = card(yp, "Data log");
        logTv = tv("0 samples recorded", 13, MUTED, false);
        gc.addView(logTv);
        LinearLayout gb = new LinearLayout(this);
        Button exp = button("Export CSV", true);
        Button clr = button("Clear", false);
        demoBtn = button("Demo mode", false);
        exp.setOnClickListener(v -> exportCsv());
        clr.setOnClickListener(v -> clearAll());
        demoBtn.setOnClickListener(v -> toggleDemo());
        for (Button bt : new Button[]{exp, clr, demoBtn})
            gb.addView(bt, rowLp(1));
        gc.addView(gb, lp(-1, -2, 0, dp(10), 0, 0));

        TextView foot = tv("Smart CSF Shunt v2.0 · KDU final-year project\nIn-vitro proof-of-concept · not a medical device", 11, MUTED, false);
        foot.setGravity(Gravity.CENTER);
        yp.addView(foot, lp(-1, -2, 0, dp(8), 0, dp(8)));

        // ---- bottom navigation ----
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(CARD);
        nav.setPadding(0, dp(2), 0, dp(6));
        String[] names = {"Overview", "Valve", "Sensors", "System"};
        String[] icons = {"◉", "◐", "∿", "⚙"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(8), 0, dp(4));
            tabIcon[i] = tv(icons[i], 18, MUTED, false);
            tabIcon[i].setGravity(Gravity.CENTER);
            tabLabel[i] = tv(names[i], 11, MUTED, true);
            tabLabel[i].setGravity(Gravity.CENTER);
            tab.addView(tabIcon[i]);
            tab.addView(tabLabel[i]);
            tab.setOnClickListener(v -> showPage(idx));
            nav.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        root.addView(sep, new LinearLayout.LayoutParams(-1, dp(1)));
        root.addView(nav);
        showPage(0);
        return root;
    }

    private void showPage(int i) {
        for (int k = 0; k < pages.length; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            tabIcon[k].setTextColor(k == i ? BRAND : MUTED);
            tabLabel[k].setTextColor(k == i ? BRAND : MUTED);
        }
        scroll.scrollTo(0, 0);
    }

    private GradientDrawable pill(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(50));
        return g;
    }

    private TextView caption(String s) {
        TextView t = tv(s, 11, MUTED, true);
        t.setLetterSpacing(0.08f);
        return t;
    }

    /** Row of two KPI cards; returns {{value, sub}, {value, sub}}. */
    private TextView[][] kpiRow(LinearLayout parent, String a, String b) {
        LinearLayout row = new LinearLayout(this);
        TextView[][] out = new TextView[2][2];
        String[] labels = {a, b};
        for (int i = 0; i < 2; i++) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(14), dp(12), dp(14), dp(12));
            c.setBackground(round(CARD, LINE));
            c.addView(caption(labels[i]));
            out[i][0] = tv("--", 22, TEXT, true);
            out[i][1] = tv(" ", 12, MUTED, false);
            c.addView(out[i][0], lp(-2, -2, 0, dp(4), 0, 0));
            c.addView(out[i][1]);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.setMargins(i == 0 ? 0 : dp(6), 0, i == 0 ? dp(6) : 0, 0);
            row.addView(c, p);
        }
        parent.addView(row, lp(-1, -2, 0, 0, 0, dp(12)));
        return out;
    }

    private Button segButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(MUTED);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.TRANSPARENT);
        g.setCornerRadius(dp(10));
        b.setBackground(g);
        b.setMinHeight(dp(42));
        b.setStateListAnimator(null);
        return b;
    }

    // ---------- small UI helpers ----------
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private GradientDrawable round(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(14));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView hint(String s) {
        TextView t = tv(s, 12, MUTED, false);
        t.setPadding(0, dp(6), 0, 0);
        return t;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        c.setBackground(round(CARD, LINE));
        if (title != null) c.addView(tv(title, 15, TEXT, true), lp(-1, -2, 0, 0, 0, dp(10)));
        parent.addView(c, lp(-1, -2, 0, 0, 0, dp(12)));
        return c;
    }

    /** Two side-by-side label/value tiles; returns the two value TextViews. */
    private TextView[] tiles(LinearLayout parent, String l1, String l2) {
        LinearLayout row = new LinearLayout(this);
        TextView[] out = new TextView[2];
        String[] labels = {l1, l2};
        for (int i = 0; i < 2; i++) {
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            t.setBackground(round(CARD2, 0));
            t.addView(caption(labels[i]));
            out[i] = tv("--", 22, TEXT, true);
            out[i].setPadding(0, dp(4), 0, 0);
            t.addView(out[i]);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.setMargins(i == 0 ? 0 : dp(5), dp(4), i == 0 ? dp(5) : 0, dp(4));
            row.addView(t, p);
        }
        parent.addView(row);
        return out;
    }

    private LinearLayout legend(String[] names, int[] colors) {
        LinearLayout l = new LinearLayout(this);
        for (int i = 0; i < names.length; i++) {
            TextView t = tv("━ " + names[i] + "    ", 12, colors[i], true);
            l.addView(t);
        }
        return l;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? ON_BRAND : TEXT);
        b.setBackground(round(primary ? BRAND : CARD2, primary ? 0 : LINE));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setMinHeight(dp(44));
        b.setStateListAnimator(null);
        return b;
    }

    /** Weighted layout params with a small gap, for buttons placed in a row. */
    private LinearLayout.LayoutParams rowLp(float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, weight);
        p.setMargins(dp(3), 0, dp(3), 0);
        return p;
    }

    private void styleSelected(Button b, boolean on) {
        GradientDrawable g = (GradientDrawable) b.getBackground();
        g.setColor(on ? BRAND : Color.TRANSPARENT);
        b.setTextColor(on ? ON_BRAND : MUTED);
    }

    private EditText num(LinearLayout parent, String label, float value) {
        parent.addView(tv(label, 12, MUTED, false), lp(-1, -2, 0, dp(10), 0, 0));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(fmt(value));
        e.setTextSize(16);
        e.setTextColor(TEXT);
        e.setBackground(round(CARD2, LINE));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        parent.addView(e, lp(-1, -2, 0, dp(4), 0, 0));
        return e;
    }

    private static String fmt(float v) {
        return (v == Math.rint(v)) ? String.valueOf((int) v) : String.valueOf(v);
    }

    private void setStatus(String s) {
        int col = (connected || demo) ? OK : (scanning || gatt != null || !userDisconnect) ? WARN : MUTED;
        statusTv.setText("● " + s);
        statusTv.setTextColor(col);
    }

    // =================================================================
    //  Settings / height compensation
    // =================================================================
    private float offset(float hCm) { return hCm * CMH2O_TO_MMHG; }

    private float[] sensorRange(float hCm) { return new float[]{icpLow + offset(hCm), icpHigh + offset(hCm)}; }

    private boolean saveSettings() {
        try {
            float nh1 = Float.parseFloat(eH1.getText().toString());
            float nh2 = Float.parseFloat(eH2.getText().toString());
            float nl = Float.parseFloat(eLow.getText().toString());
            float nh = Float.parseFloat(eHigh.getText().toString());
            float no = Float.parseFloat(eOpen.getText().toString());
            if (!(nl < nh)) { settingsMsg.setText("Low limit must be smaller than high limit."); return false; }
            if (no <= 0 || no > 360) { settingsMsg.setText("Open angle must be 1–360°."); return false; }
            h1 = nh1; h2 = nh2; icpLow = nl; icpHigh = nh; openDeg = no;
            prefs.edit().putFloat("h1", h1).putFloat("h2", h2).putFloat("low", icpLow)
                    .putFloat("high", icpHigh).putFloat("openDeg", openDeg).apply();
            updateRangeTexts();
            settingsMsg.setText("Saved.");
            return true;
        } catch (NumberFormatException e) {
            settingsMsg.setText("Please enter valid numbers.");
            return false;
        }
    }

    private void updateRangeTexts() {
        normTv.setText(String.format(Locale.US, "Normal: %s – %s mmHg", fmt(icpLow), fmt(icpHigh)));
        float[] r1 = sensorRange(h1), r2 = sensorRange(h2);
        p1RangeTv.setText(String.format(Locale.US, "%.1f – %.1f", r1[0], r1[1]));
        p2RangeTv.setText(String.format(Locale.US, "%.1f – %.1f", r2[0], r2[1]));
        pChart.setBand(icpLow, icpHigh);
    }

    private void sendRanges() {
        if (!saveSettings()) return;
        float[] r1 = sensorRange(h1), r2 = sensorRange(h2);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(9).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.put((byte) 0x10);
        for (float v : new float[]{r1[0], r1[1], r2[0], r2[1]}) bb.putShort((short) Math.round(v * 10));
        if (sendCommand(bb.array()))
            settingsMsg.setText(String.format(Locale.US, "Sent: S1 %.1f–%.1f, S2 %.1f–%.1f mmHg", r1[0], r1[1], r2[0], r2[1]));
    }

    // =================================================================
    //  Permissions
    // =================================================================
    private String[] neededPerms() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private boolean hasPerms() {
        for (String p : neededPerms())
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_PERMS) return;
        if (hasPerms()) ensureReadyThenScan();
        else { setStatus("Bluetooth permission denied"); userDisconnect = true; refreshConnectBtn(); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_BT_ON) {
            if (adapter != null && adapter.isEnabled()) startScan();
            else { setStatus("Bluetooth is off"); userDisconnect = true; refreshConnectBtn(); }
        }
    }

    // =================================================================
    //  BLE: scan → connect → discover → enable notify
    // =================================================================
    private void onConnectClicked() {
        if (demo) toggleDemo();
        if (scanning || connected || gatt != null) {
            userDisconnect = true;
            stopAll();
            setStatus("Disconnected");
        } else {
            userDisconnect = false;
            ensureReadyThenScan();
        }
        refreshConnectBtn();
    }

    private void ensureReadyThenScan() {
        if (adapter == null) { setStatus("This phone has no Bluetooth"); return; }
        if (!hasPerms()) { requestPermissions(neededPerms(), REQ_PERMS); return; }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT_ON);
            return;
        }
        startScan();
    }

    private void refreshConnectBtn() {
        boolean on = scanning || connected || gatt != null;
        connectBtn.setText(on ? "Disconnect" : "Connect");
        ((GradientDrawable) connectBtn.getBackground()).setColor(on ? CARD2 : BRAND);
        connectBtn.setTextColor(on ? TEXT : ON_BRAND);
    }

    private final Runnable scanTimeout = () -> {
        if (!scanning) return;
        stopScan();
        if (!userDisconnect) {
            setStatus("SmartShunt not found – retrying…");
            ui.postDelayed(this::startScanIfWanted, 2000);
        }
        refreshConnectBtn();
    };

    private void startScanIfWanted() { if (!userDisconnect && !connected && gatt == null) startScan(); }

    private void startScan() {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { setStatus("Bluetooth not ready"); return; }
        List<ScanFilter> filters = new ArrayList<>();
        filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SVC_UUID)).build());
        filters.add(new ScanFilter.Builder().setDeviceName("SmartShunt").build());
        ScanSettings st = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        scanner.startScan(filters, st, scanCb);
        scanning = true;
        setStatus("Scanning for SmartShunt…");
        ui.removeCallbacks(scanTimeout);
        ui.postDelayed(scanTimeout, 12000);
        refreshConnectBtn();
    }

    private void stopScan() {
        if (scanning && scanner != null) {
            try { scanner.stopScan(scanCb); } catch (Exception ignored) { }
        }
        scanning = false;
        ui.removeCallbacks(scanTimeout);
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            ui.post(() -> {
                if (!scanning) return;
                stopScan();
                BluetoothDevice dev = r.getDevice();
                devName = dev.getName() != null ? dev.getName() : "SmartShunt";
                rssi = r.getRssi();
                setStatus("Connecting to " + devName + "…");
                gatt = dev.connectGatt(MainActivity.this, false, gattCb, BluetoothDevice.TRANSPORT_LE);
                refreshConnectBtn();
            });
        }

        @Override
        public void onScanFailed(int err) {
            ui.post(() -> { scanning = false; setStatus("Scan failed (" + err + ")"); refreshConnectBtn(); });
        }
    };

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            ui.post(() -> {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    setStatus("Discovering services…");
                    g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    g.close();
                    if (g == gatt) onLinkLost();
                }
            });
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            ui.post(() -> {
                BluetoothGattService s = g.getService(SVC_UUID);
                if (s == null) { setStatus("Shunt service not found"); g.disconnect(); return; }
                BluetoothGattCharacteristic data = s.getCharacteristic(DATA_UUID);
                cmdChr = s.getCharacteristic(CMD_UUID);
                if (data == null) { setStatus("Data characteristic missing"); g.disconnect(); return; }
                g.setCharacteristicNotification(data, true);
                BluetoothGattDescriptor cccd = data.getDescriptor(CCCD_UUID);
                if (cccd == null) { setStatus("Notify descriptor missing"); g.disconnect(); return; }
                gattBusy = true;
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                } else {
                    cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(cccd);
                }
            });
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            ui.post(() -> {
                gattBusy = false;
                connected = true;
                linkStart = System.currentTimeMillis();
                lastSeq = -1;
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                setStatus("Connected · " + devName);
                refreshConnectBtn();
                pumpQueue();
            });
        }

        // Android 13+
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            final byte[] v = value.clone();
            ui.post(() -> handleBytes(v));
        }

        // Android 12 and older
        @Override
        @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            final byte[] v = c.getValue() != null ? c.getValue().clone() : null;
            ui.post(() -> handleBytes(v));
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            ui.post(() -> {
                gattBusy = false;
                if (status != BluetoothGatt.GATT_SUCCESS) toast("Command failed (" + status + ")");
                pumpQueue();
            });
        }

        @Override
        public void onReadRemoteRssi(BluetoothGatt g, int r, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) ui.post(() -> {
                rssi = r;
                rssiAvg = Float.isNaN(rssiAvg) ? r : rssiAvg * 0.9f + r * 0.1f;
            });
        }
    };

    private void onLinkLost() {
        boolean wasConnected = connected;
        connected = false;
        gatt = null;
        cmdChr = null;
        gattBusy = false;
        cmdQueue.clear();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!userDisconnect) {
            if (wasConnected) reconnects++;
            setStatus("Link lost – reconnecting…");
            ui.postDelayed(this::startScanIfWanted, 1500);
        } else {
            setStatus("Disconnected");
        }
        refreshConnectBtn();
    }

    private void stopAll() {
        stopScan();
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) { }
            gatt = null;
        }
        connected = false;
        cmdChr = null;
        gattBusy = false;
        cmdQueue.clear();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (connectBtn != null) refreshConnectBtn();
    }

    // ---------- command queue (Android allows one GATT operation at a time) ----------
    private boolean sendCommand(byte[] cmd) {
        if (demo) { demoCommand(cmd[0]); return true; }
        if (!connected || cmdChr == null) { toast("Connect to the implant first"); return false; }
        cmdQueue.add(cmd);
        pumpQueue();
        return true;
    }

    @SuppressWarnings("deprecation")
    private void pumpQueue() {
        if (gatt == null || cmdChr == null || gattBusy || cmdQueue.isEmpty()) return;
        byte[] v = cmdQueue.poll();
        gattBusy = true;
        boolean ok;
        if (Build.VERSION.SDK_INT >= 33) {
            ok = gatt.writeCharacteristic(cmdChr, v, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                    == BluetoothGatt.GATT_SUCCESS;
        } else {
            cmdChr.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            cmdChr.setValue(v);
            ok = gatt.writeCharacteristic(cmdChr);
        }
        if (!ok) { gattBusy = false; toast("Write failed – try again"); }
    }

    // =================================================================
    //  Data handling
    // =================================================================
    private void handleBytes(byte[] b) {
        ShuntPacket p = ShuntPacket.parse(b);
        if (p == null) return;

        rxCount++;
        if (lastSeq >= 0) {
            int gap = (p.seq - lastSeq - 1 + 65536) % 65536;
            if (gap > 0 && gap < 1000) lost += gap;
        }
        lastSeq = p.seq;

        float icp = ((p.p1 - offset(h1)) + (p.p2 - offset(h2))) / 2f;

        // ---- ICP hero ----
        icpTv.setText(String.format(Locale.US, "%.1f", icp));
        int stateCol;
        if (icp > icpHigh) { icpStateTv.setText("HIGH"); stateCol = BAD; }
        else if (icp < icpLow) { icpStateTv.setText("LOW"); stateCol = WARN; }
        else { icpStateTv.setText("NORMAL"); stateCol = OK; }
        icpStateTv.setTextColor(stateCol);
        icpTv.setTextColor(stateCol == OK ? TEXT : stateCol);
        icpStateTv.setBackground(pill((stateCol & 0x00FFFFFF) | 0x33000000));

        // ---- valve / encoder ----
        double rev = p.revolutions();
        double ang = p.shaftAngleDeg();
        gauge.set((float) ang, p.valve, openDeg);
        valveStateTv.setText(p.valve < VALVE.length ? VALVE[p.valve] : "?");
        valveStateTv.setTextColor(p.valve == 1 ? OK : p.valve == 2 ? WARN : p.valve == 3 ? BAD : C1);
        encTv.setText(String.valueOf(p.enc));
        cprTv.setText(String.valueOf(p.cpr));
        revTv.setText(String.format(Locale.US, "%.2f", rev));
        angleTv.setText(String.format(Locale.US, "%.1f°", ang));
        double pct = Math.max(0, Math.min(100, ang / openDeg * 100));
        openPctTv.setText(String.format(Locale.US, "%.0f %%", pct));
        if (p.valve == 1 && prevValve != 1 && prevValve != -1) valveOpenCycles++;
        if (p.valve == 0 || p.valve == 1) prevValve = p.valve;
        if (prevValve == -1) prevValve = p.valve;
        cyclesTv.setText(String.valueOf(valveOpenCycles));
        ovValve.setText(p.valve < VALVE.length ? VALVE[p.valve] : "?");
        ovValve.setTextColor(valveStateTv.getCurrentTextColor());
        ovValveSub.setText(String.format(Locale.US, "%.0f° · %.0f %% open · %s", ang, pct, p.manual ? "manual" : "auto"));
        modeTv.setText("Mode: " + (p.manual ? "Manual" : "Auto (closed loop)"));
        styleSelected(btnAuto, !p.manual);
        styleSelected(btnOpen, p.manual && p.valve == 1);
        styleSelected(btnClose, p.manual && p.valve == 0);

        // ---- pressure ----
        p1Tv.setText(String.format(Locale.US, "%.2f", p.p1));
        p2Tv.setText(String.format(Locale.US, "%.2f", p.p2));
        dpTv.setText(String.format(Locale.US, "ΔP (P1 − P2): %.2f mmHg", p.p1 - p.p2));
        pChart.add(p.p1, p.p2, icp);

        // ---- IMU ----
        pitchTv.setText(String.format(Locale.US, "%.1f°", p.pitch));
        rollTv.setText(String.format(Locale.US, "%.1f°", p.roll));
        postureTv.setText("Posture: " + POSTURE[p.posture & 7]);
        imuChart.add(p.pitch, p.roll);

        // ---- flow ----
        flowTv.setText(String.format(Locale.US, "%.1f", p.flowUlMin));
        flowHTv.setText(String.format(Locale.US, "%.2f", p.flowUlMin * 60f / 1000f));
        fChart.add(p.flowUlMin);
        ovFlow.setText(String.format(Locale.US, "%.1f µl/min", p.flowUlMin));
        ovFlowSub.setText(String.format(Locale.US, "%.2f ml/h", p.flowUlMin * 60f / 1000f));
        ovPost.setText(POSTURE[p.posture & 7]);
        ovPostSub.setText(String.format(Locale.US, "pitch %.0f° · roll %.0f°", p.pitch, p.roll));

        // ---- alarms ----
        List<String> al = new ArrayList<>();
        if (p.highIcp()) al.add("High ICP – valve should be draining");
        if (p.lowIcp()) al.add("Low ICP – over-drainage risk");
        if (p.blockage()) al.add("Possible catheter blockage (pressure high, no flow)");
        if (p.sensorErr()) al.add("Sensor error");
        if (p.valve == 3) al.add("Valve motor stalled / did not reach position");
        float[] r1 = sensorRange(h1), r2 = sensorRange(h2);
        if (!p.highIcp() && (p.p1 > r1[1] || p.p2 > r2[1])) al.add("Sensor above its compensated range");
        if (connected && rssi < -90) al.add("Weak BLE signal (" + rssi + " dBm)");
        String alarm = al.isEmpty() ? "" : "⚠ " + String.join("\n⚠ ", al);
        alarmTv.setText(alarm);
        alarmTv.setVisibility(al.isEmpty() ? View.GONE : View.VISIBLE);
        if (!alarm.isEmpty() && lastAlarm.isEmpty()) vibrate();
        lastAlarm = alarm;

        // ---- link stats ----
        updateLinkStats();

        // ---- log ----
        log.add(String.format(Locale.US, "%s,%d,%.2f,%.2f,%.2f,%.1f,%d,%d,%.3f,%.1f,%.1f,%.1f,%s,%s,%s,%d,%d",
                new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).format(new Date()),
                p.seq, p.p1, p.p2, icp, p.flowUlMin, p.enc, p.cpr, rev, ang, p.pitch, p.roll,
                POSTURE[p.posture & 7], p.valve < VALVE.length ? VALVE[p.valve] : "?",
                p.manual ? "manual" : "auto", p.flags, demo ? 0 : rssi));
        if (log.size() > MAX_LOG) log.remove(0);
        logTv.setText(log.size() + " samples recorded");
    }

    private void updateLinkStats() {
        if (demo) {
            rssiTv.setText("demo"); rssiAvgTv.setText("demo");
            ovRssi.setText("Demo"); ovRssi.setTextColor(MUTED);
        } else if (connected) {
            rssiTv.setText(String.valueOf(rssi));
            rssiTv.setTextColor(rssi > -70 ? OK : rssi > -85 ? WARN : BAD);
            ovRssi.setText(rssi + " dBm");
            ovRssi.setTextColor(rssiTv.getCurrentTextColor());
            rssiAvgTv.setText(Float.isNaN(rssiAvg) ? "--" : String.format(Locale.US, "%.0f", rssiAvg));
        }
        int total = rxCount + lost;
        lossTv.setText(total == 0 ? "--" : String.format(Locale.US, "%.1f %%", lost * 100f / total));
        rxTv.setText(String.valueOf(rxCount));
        ovRssiSub.setText("loss " + lossTv.getText());
    }

    private final Runnable tick1s = new Runnable() {
        @Override
        public void run() {
            if (connected && gatt != null && !gattBusy) gatt.readRemoteRssi();
            if (connected) {
                long s = (System.currentTimeMillis() - linkStart) / 1000;
                uptimeTv.setText(String.format(Locale.US, "Connected time: %d:%02d · reconnects: %d",
                        s / 60, s % 60, reconnects));
                updateLinkStats();
                if (!demo) setStatus(String.format(Locale.US, "Connected · %s · %d dBm", devName, rssi));
            }
            ui.postDelayed(this, 1000);
        }
    };

    private void vibrate() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) { }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void clearAll() {
        log.clear();
        rxCount = 0; lost = 0; lastSeq = -1; valveOpenCycles = 0;
        pChart.clear(); fChart.clear(); imuChart.clear();
        logTv.setText("0 samples recorded");
        updateLinkStats();
        cyclesTv.setText("0");
    }

    // =================================================================
    //  CSV export (saved to Downloads, then share sheet)
    // =================================================================
    private void exportCsv() {
        if (log.isEmpty()) { toast("No data recorded yet"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "# Smart CSF Shunt log; h1=%.1fcm; h2=%.1fcm; normal=%.1f-%.1fmmHg; openDeg=%.0f\n",
                h1, h2, icpLow, icpHigh, openDeg));
        sb.append("time,seq,p1_mmHg,p2_mmHg,icp_est_mmHg,flow_ul_min,encoder_count,cpr,revolutions,shaft_angle_deg,pitch_deg,roll_deg,posture,valve,mode,flags,rssi_dBm\n");
        for (String r : log) sb.append(r).append('\n');
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        String name = "shunt_log_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".csv";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("could not create file");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) { os.write(bytes); }
                toast("Saved to Downloads/" + name);
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/csv");
                share.putExtra(Intent.EXTRA_STREAM, uri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, "Share CSV log"));
            } else {
                File f = new File(getExternalFilesDir(null), name);
                try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
                toast("Saved: " + f.getAbsolutePath());
            }
        } catch (Exception e) {
            toast("Export failed: " + e.getMessage());
        }
    }

    // =================================================================
    //  Demo mode – simulated packets, no hardware needed
    // =================================================================
    private final Runnable demoTick = new Runnable() {
        @Override
        public void run() {
            if (!demo) return;
            demoT += 0.5f;
            int cpr = 2800;
            float base = 11 + 6 * (float) Math.sin(demoT / 12) + (float) (Math.random() - 0.5);
            float icp = demoOpen ? base - 3 : base;
            if (!demoManual) { if (icp > 15) demoOpen = true; else if (icp < 9) demoOpen = false; }
            int target = demoOpen ? Math.round(openDeg / 360f * cpr) : 0;
            int step = 120;
            int valve;
            if (Math.abs(target - demoEnc) <= step) { demoEnc = target; valve = demoOpen ? 1 : 0; }
            else { demoEnc += target > demoEnc ? step : -step; valve = 2; }
            float p1 = icp + offset(h1) + (float) Math.random() * 0.2f;
            float p2 = icp + offset(h2) - 0.3f + (float) Math.random() * 0.2f;
            float flow = valve == 1 ? 350 + (float) Math.random() * 40 : (float) Math.random() * 5;
            int posture = ((int) (demoT / 30)) % 2;
            float pitch = posture == 1 ? 80 + (float) Math.random() * 3 : 5 + (float) Math.random() * 3;
            float roll = (float) (Math.random() * 4 - 2);
            int flags = (icp > 15 ? 0x01 : 0) | (icp < 5 ? 0x02 : 0) | (demoManual ? 0x10 : 0) | (posture << 5);
            handleBytes(ShuntPacket.build(p1, p2, flow, demoEnc, cpr, pitch, roll, valve, flags, demoSeq++ & 0xFFFF));
            setStatus("Demo mode · simulated data");
            ui.postDelayed(this, 500);
        }
    };
    private boolean demoManual = false;

    private void demoCommand(byte c) {
        switch (c) {
            case 0x01: demoManual = true; demoOpen = true; break;
            case 0x02: demoManual = true; demoOpen = false; break;
            case 0x03: demoManual = false; break;
            case 0x04: demoEnc = 0; demoOpen = false; break;
            default: break;
        }
    }

    private void toggleDemo() {
        if (demo) {
            demo = false;
            ui.removeCallbacks(demoTick);
            demoBtn.setText("Demo mode");
            setStatus("Disconnected");
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            return;
        }
        if (connected || scanning) { userDisconnect = true; stopAll(); }
        demo = true;
        demoBtn.setText("Stop demo");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.post(demoTick);
    }
}
