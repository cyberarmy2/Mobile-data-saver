package com.datasaver.app;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import java.util.*;

public class BlockService extends VpnService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ParcelFileDescriptor tunnel;
    private Set<String> active = new HashSet<>();
    private String front = "";
    private long lastCheck;
    private final Runnable check = new Runnable() {
        public void run() {
            if (update()) handler.postDelayed(this, 1500);
        }
    };

    static boolean isProtected(Context c, String p) {
        TelecomManager phone = c.getSystemService(TelecomManager.class);
        return p.equals("android") || p.equals(c.getPackageName())
            || p.equals("com.google.android.gms") || p.equals("com.google.android.gsf")
            || p.equals("com.android.phone") || p.equals("com.android.systemui")
            || p.equals(Telephony.Sms.getDefaultSmsPackage(c))
            || p.equals(phone.getDefaultDialerPackage());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("saver", "Data Saver", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "saver")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Data Saver is on")
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .build());
        handler.removeCallbacks(check);
        handler.post(check);
        return START_STICKY;
    }

    private boolean update() {
        Set<String> blocked = getSharedPreferences("saver", MODE_PRIVATE)
            .getStringSet("blocked", new HashSet<>());
        trackFront();
        boolean screenOn = getSystemService(PowerManager.class).isInteractive();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkCapabilities net = cm.getNetworkCapabilities(cm.getActiveNetwork());
        boolean wifi = net != null && net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        Set<String> wanted = new HashSet<>();
        if (!wifi) {
            for (String p : blocked) {
                if (!(screenOn && p.equals(front)) && !isProtected(this, p)) wanted.add(p);
            }
        }
        if (!wanted.equals(active)) apply(wanted);
        if (blocked.isEmpty()) {
            stopForeground(true);
            stopSelf();
            return false;
        }
        return true;
    }

    private void trackFront() {
        long now = System.currentTimeMillis();
        UsageEvents events = getSystemService(UsageStatsManager.class)
            .queryEvents(lastCheck == 0 ? now - 3600000 : lastCheck - 2000, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) front = e.getPackageName();
        }
        lastCheck = now;
    }

    // Only the listed apps enter this tunnel, and their traffic goes nowhere
    private void apply(Set<String> wanted) {
        ParcelFileDescriptor next = null;
        Builder b = new Builder().setSession("Data Saver")
            .addAddress("10.1.10.1", 32).addRoute("0.0.0.0", 0)
            .addAddress("fd00:1::1", 128).addRoute("::", 0);
        int count = 0;
        for (String p : wanted) {
            try {
                b.addAllowedApplication(p);
                count++;
            } catch (Exception ignored) { }
        }
        // With no apps listed, a tunnel would block everything, so skip it
        if (count > 0) {
            next = b.establish();
            if (next == null) return;
        }
        closeTunnel();
        tunnel = next;
        active = wanted;
    }

    private void closeTunnel() {
        try {
            if (tunnel != null) tunnel.close();
        } catch (Exception ignored) { }
        tunnel = null;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(check);
        closeTunnel();
        super.onDestroy();
    }
          }
