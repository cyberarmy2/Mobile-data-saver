package com.datasaver.app;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.*;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setFitsSystemWindows(true);

        root.addView(label("Data Saver", 26));
        root.addView(label("Stop wasting your data. Use Data Saver to make your data last longer.", 16));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView sign = label("Made with \u2764\uFE0F for humanity", 14);
        sign.setGravity(Gravity.CENTER);
        root.addView(sign);
        setContentView(root);
    }

    private TextView label(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.rgb(20, 32, 26));
        t.setPadding(48, 20, 48, 20);
        return t;
    }

    @Override
    protected void onResume() {
        super.onResume();
        list.removeAllViews();
        AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        if (ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), getPackageName()) != AppOpsManager.MODE_ALLOWED) {
            Button b = new Button(this);
            b.setText("Allow usage access");
            b.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            list.addView(b);
            return;
        }
        if (!blocked().isEmpty() && VpnService.prepare(this) == null) startSaver();
        list.addView(label("Loading...", 16));
        new Thread(this::load).start();
    }

    private void load() {
        long now = System.currentTimeMillis();
        Map<Integer, Long> usage = new HashMap<>();
        long total = 0;
        try (NetworkStats stats = getSystemService(NetworkStatsManager.class).querySummary(
                ConnectivityManager.TYPE_MOBILE, null, now - 30L * 24 * 60 * 60 * 1000, now)) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket);
                long bytes = bucket.getRxBytes() + bucket.getTxBytes();
                usage.merge(bucket.getUid(), bytes, Long::sum);
                total += bytes;
            }
        } catch (Exception e) {
            runOnUiThread(() -> {
                list.removeAllViews();
                list.addView(label("Could not read data usage", 16));
            });
            return;
        }
        List<Map.Entry<Integer, Long>> items = new ArrayList<>(usage.entrySet());
        items.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long sum = total;
        runOnUiThread(() -> show(items, sum));
    }

    private void show(List<Map.Entry<Integer, Long>> items, long total) {
        list.removeAllViews();
        list.addView(label("Mobile data, last 30 days: "
            + Formatter.formatFileSize(this, total), 18));
        PackageManager pm = getPackageManager();
        for (Map.Entry<Integer, Long> item : items) {
            int uid = item.getKey();
            String pkg = null;
            String name = "System or other app";
            if (uid == NetworkStats.Bucket.UID_TETHERING) name = "Hotspot";
            if (uid == NetworkStats.Bucket.UID_REMOVED) name = "Removed apps";
            String[] names = pm.getPackagesForUid(uid);
            if (names != null) {
                for (String p : names) {
                    try {
                        name = pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString();
                        pkg = p;
                        break;
                    } catch (PackageManager.NameNotFoundException ignored) { }
                }
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, 0, 32, 0);
            String size = Formatter.formatFileSize(this, item.getValue());
            row.addView(label(name + "\n" + size, 16), new LinearLayout.LayoutParams(0, -2, 1));
            if (pkg != null && BlockService.isProtected(this, pkg)) {
                row.addView(label("Protected", 14));
            } else if (pkg != null && pm.getLaunchIntentForPackage(pkg) != null) {
                String target = pkg;
                Button b = new Button(this);
                b.setText(blocked().contains(target) ? "Blocked" : "Block");
                b.setOnClickListener(v -> toggle(target, b));
                row.addView(b);
            }
            list.addView(row);
        }
    }

    private Set<String> blocked() {
        return new HashSet<>(getSharedPreferences("saver", MODE_PRIVATE)
            .getStringSet("blocked", new HashSet<>()));
    }

    private void toggle(String pkg, Button b) {
        Set<String> set = blocked();
        if (!set.remove(pkg)) set.add(pkg);
        getSharedPreferences("saver", MODE_PRIVATE).edit().putStringSet("blocked", set).apply();
        b.setText(set.contains(pkg) ? "Blocked" : "Block");
        Intent ask = VpnService.prepare(this);
        if (ask == null) startSaver();
        else if (!set.isEmpty()) startActivityForResult(ask, 1);
    }

    private void startSaver() {
        startForegroundService(new Intent(this, BlockService.class));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK) startSaver();
    }
                }
