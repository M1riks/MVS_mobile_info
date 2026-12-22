package com.example.perfmon;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.Locale;

public class MainActivity extends Activity {

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long lastCpu = 0, lastIdle = 0;
    private File logFile;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        logFile = new File(getFilesDir(), "metrics.log");

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);

        h.postDelayed(poll, 3000);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            pushMetrics();
            h.postDelayed(this, 3000);
        }
    };

    private void pushMetrics() {
        long cpu = cpuPercent();
        long memMb = memMb();
        int threads = threads();

        String js = String.format(Locale.US,
                "window.onNativeMetrics && window.onNativeMetrics('{\"cpu\":%d,\"mem\":%d,\"threads\":%d}')",
                cpu, memMb, threads);
        web.evaluateJavascript(js, null);
    }

    private long cpuPercent() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = r.readLine();
            if (line == null) return -1;
            String[] p = line.trim().split("\\s+");
            long total = 0;
            for (int i = 1; i < p.length; i++) total += Long.parseLong(p[i]);
            long idle = Long.parseLong(p[4]);

            long dTotal = total - lastCpu;
            long dIdle = idle - lastIdle;
            lastCpu = total;
            lastIdle = idle;
            if (dTotal <= 0) return -1;
            return Math.round(100.0 * (dTotal - dIdle) / dTotal);
        } catch (Exception e) {
            return -1;
        }
    }

    private long memMb() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("VmRSS:")) {
                    String[] p = line.trim().split("\\s+");
                    return Long.parseLong(p[1]) / 1024;
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private int threads() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("Threads:")) {
                    return Integer.parseInt(line.trim().split("\\s+")[1]);
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private class Bridge {
        @JavascriptInterface
        public void saveMetrics(String json) {
            try (FileWriter fw = new FileWriter(logFile, true)) {
                fw.write(json + "\n");
            } catch (Exception e) {
                android.util.Log.e("perfmon", "write fail", e);
            }
        }

        @JavascriptInterface
        public String readLog() {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new FileReader(logFile))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            } catch (Exception e) {
                return "лог пуст или недоступен: " + e.getMessage();
            }
            return sb.length() == 0 ? "лог пуст" : sb.toString();
        }
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}