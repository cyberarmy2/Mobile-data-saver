package com.datasaver.app;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.format.Formatter;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private TextView text;
    private Button button;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 48, 48, 48);
        box.setFitsSystemWindows(true);

        TextView title = new TextView(this);
        title.setText("Stop wasting your data.\nUse Data Saver to make your data last longer.");
        title.setTextSize(20);
        box.addView(title);

        button = new Button(this);
        button.setText("Allow usage access");
        button.setOnClickListener(v ->
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        box.addView(button);

        text = new TextView(this);
        text.setTextSize(16);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        box.addView(scroll);
        setContentView(box);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        boolean allowed = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
        button.setVisibility(allowed ? Button.GONE : Button.VISIBLE);
        if (!allowed) {
            text.setText("Tap the button, choose Data Saver, turn access on, then come back.");
            return;
        }
        text.setText("Loading...");
        new Thread(() -> {
            String report = buildReport();
            runOnUiThread(() -> text.setText(report));
        }).start();
    }

    private String buildReport() {
        NetworkStatsManager manager = getSystemService(NetworkStatsManager.class);
        long now = System.currentTimeMillis();
        long start = now - 30L * 24 * 60 * 60 * 1000;
        Map<Integer, Long> usage = new HashMap<>();
        long total = 0;
        try (NetworkStats stats = manager.querySummary(
                ConnectivityManager.TYPE_MOBILE, null, start, now)) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket);
                long bytes = bucket.getRxBytes() + bucket.getTxBytes();
                usage.merge(bucket.getUid(), bytes, Long::sum);
                total += bytes;
            }
        } catch (Exception e) {
            return "Could not read data usage: " + e.getMessage();
        }
        List<Map.Entry<Integer, Long>> list = new ArrayList<>(usage.entrySet());
        list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        StringBuilder out = new StringBuilder("Mobile data, last 30 days: "
            + Formatter.formatFileSize(this, total) + "\n\n");
        for (Map.Entry<Integer, Long> item : list) {
            out.append(appName(item.getKey())).append("\n")
               .append(Formatter.formatFileSize(this, item.getValue())).append("\n\n");
        }
        return out.toString();
    }

    private String appName(int uid) {
        if (uid == NetworkStats.Bucket.UID_TETHERING) return "Hotspot";
        if (uid == NetworkStats.Bucket.UID_REMOVED) return "Removed apps";
        PackageManager pm = getPackageManager();
        String[] names = pm.getPackagesForUid(uid);
        if (names != null) {
            for (String name : names) {
                try {
                    return pm.getApplicationLabel(pm.getApplicationInfo(name, 0)).toString();
                } catch (PackageManager.NameNotFoundException ignored) { }
            }
        }
        return "System or other app (" + uid + ")";
    }
    }
