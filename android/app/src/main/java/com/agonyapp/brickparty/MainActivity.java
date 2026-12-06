package com.agonyapp.brickparty;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.Locale;
import java.util.Random;

public class MainActivity extends Activity {

    private static final String CHANNEL = "marco";
    private static final String START = "file:///android_asset/index.html";

    private WebView web;
    private TextToSpeech tts;
    private boolean ttsOk = false;
    private volatile boolean inRun = false;
    private long backT = 0;
    private int notifId = 100;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    private static final String[][] LEAVE = {
            {"Marco", "perché te ne sei andato?"},
            {"Marco", "il muro si sta richiudendo senza di te"},
            {"BRICK PARTY", "la palla è ancora in aria. torna."},
            {"Marco", "ti sto aspettando al buio"},
            {"Numero sconosciuto", "lo so che stai leggendo"}
    };

    private final Runnable leaveNotif = () -> {
        String[] m = LEAVE[rnd.nextInt(LEAVE.length)];
        postNotif(m[0], m[1]);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.loadUrl(START + hashFor(getIntent()));

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(Locale.ITALIAN);
                ttsOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });

        createChannel();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        hideSystemUI();
    }

    private String hashFor(Intent i) {
        if (i == null) return "";
        String open = i.getStringExtra("open");
        return open == null ? "" : "#" + open;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String open = intent.getStringExtra("open");
        if (open != null && web != null) {
            web.evaluateJavascript("window.__open&&window.__open('" + open.replaceAll("[^a-z]", "") + "')", null);
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.__back?window.__back():false", value -> {
            if ("true".equals(value)) return;
            long now = System.currentTimeMillis();
            if (now - backT < 2200) {
                finish();
            } else {
                backT = now;
                Toast.makeText(this, "Premi ancora per uscire. Se ci riesci.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    protected void onPause() {
        if (web != null) web.evaluateJavascript("window.__pause&&window.__pause()", null);
        if (inRun) handler.postDelayed(leaveNotif, 40000);
        if (tts != null) tts.stop();
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(leaveNotif);
        if (web != null) web.onResume();
        hideSystemUI();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(leaveNotif);
        if (tts != null) tts.shutdown();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Messaggi dal muro", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Qualcuno dentro il cabinato vuole parlarti");
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 80, 120, 80});
        ch.setLightColor(Color.RED);
        nm.createNotificationChannel(ch);
    }

    private boolean postNotif(String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (!nm.areNotificationsEnabled()) return false;
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_eye)
                .setColor(Color.rgb(200, 16, 28))
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        nm.notify(notifId++, n);
        return true;
    }

    private class Bridge {
        @JavascriptInterface
        public void say(String text, float pitch, float rate) {
            if (!ttsOk || tts == null) return;
            tts.setPitch(Math.max(0.1f, pitch * 1.3f));
            tts.setSpeechRate(Math.max(0.3f, rate));
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bp");
        }

        @JavascriptInterface
        public void vibrate(String json) {
            try {
                JSONArray a = new JSONArray(json);
                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                if (a.length() == 1) {
                    v.vibrate(VibrationEffect.createOneShot(Math.max(1, a.getLong(0)), VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    long[] p = new long[a.length() + 1];
                    p[0] = 0;
                    for (int k = 0; k < a.length(); k++) p[k + 1] = a.getLong(k);
                    v.vibrate(VibrationEffect.createWaveform(p, -1));
                }
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public boolean notify(String title, String text) {
            try {
                return postNotif(title, text);
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public int battery() {
            BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
            return bm == null ? 50 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        }

        @JavascriptInterface
        public String device() {
            return Build.MANUFACTURER + " " + Build.MODEL;
        }

        @JavascriptInterface
        public void setInRun(boolean v) {
            inRun = v;
        }
    }
}
