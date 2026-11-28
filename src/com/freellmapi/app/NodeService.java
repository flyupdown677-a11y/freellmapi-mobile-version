package com.freellmapi.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.security.SecureRandom;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class NodeService extends Service {
    public static final String ACTION_RESTART = "com.freellmapi.app.ACTION_RESTART";
    private static final String TAG = "FreeLLMAPI-Service";
    private static final String CHANNEL_ID = "freellmapi_service_channel";
    private static final int NOTIFICATION_ID = 3001;

    // Shared in-process diagnostics so MainActivity displays real startup stage/errors
    public static volatile String currentStage = "Initializing service...";
    public static volatile String lastErrorLine = "";

    private PowerManager.WakeLock wakeLock;
    private Process nodeProcess;
    private Thread processThread;
    private volatile boolean isRunning = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("FreeLLMAPI is starting..."));
        acquireWakeLock();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_RESTART.equals(intent.getAction())) {
            Log.i(TAG, "Restart action received, killing existing node process...");
            currentStage = "Restarting local server...";
            lastErrorLine = "";
            killExistingNode();
            isRunning = false;
        }

        if (!isRunning || nodeProcess == null) {
            isRunning = true;
            lastErrorLine = "";
            processThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ensureAppAssetsExtracted();
                        startNodeServer();
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to run Node server", e);
                        lastErrorLine = "Service error: " + e.getMessage();
                        currentStage = "Startup failed";
                    } finally {
                        isRunning = false;
                    }
                }
            });
            processThread.start();
        }
        return START_STICKY;
    }

    private void killExistingNode() {
        try {
            if (nodeProcess != null) {
                nodeProcess.destroy();
                try {
                    nodeProcess.destroyForcibly();
                } catch (Throwable ignored) {}
                nodeProcess = null;
            }
            try {
                Runtime.getRuntime().exec(new String[]{"pkill", "-9", "-f", "libnode.so"}).waitFor();
            } catch (Throwable ignored) {}
        } catch (Exception e) {
            Log.w(TAG, "Error killing existing node process", e);
        }
    }

    private void ensureAppAssetsExtracted() throws Exception {
        SharedPreferences prefs = getSharedPreferences("freellmapi_prefs", MODE_PRIVATE);
        long lastVersion = prefs.getLong("installed_version", -1);
        long currentVersion = 1;
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            currentVersion = pInfo.versionCode;
        } catch (Exception ignored) {}

        File appDir = new File(getFilesDir(), "app");
        File indexJs = new File(appDir, "server/dist/index.js");

        if (!indexJs.exists() || lastVersion != currentVersion) {
            currentStage = "Unpacking server bundle (first run)...";
            Log.i(TAG, "Extracting server-bundle.zip to " + appDir.getAbsolutePath());
            if (appDir.exists()) {
                deleteRecursive(appDir);
            }
            appDir.mkdirs();

            InputStream is = new BufferedInputStream(getAssets().open("server-bundle.zip"), 65536);
            ZipInputStream zis = new ZipInputStream(is);
            ZipEntry entry;
            byte[] buffer = new byte[65536];
            int fileCount = 0;
            String canonicalAppDir = appDir.getCanonicalPath() + File.separator;

            while ((entry = zis.getNextEntry()) != null) {
                File targetFile = new File(appDir, entry.getName());
                if (!targetFile.getCanonicalPath().startsWith(canonicalAppDir)
                        && !targetFile.getCanonicalPath().equals(appDir.getCanonicalPath())) {
                    throw new SecurityException("Blocked zip path traversal: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    targetFile.mkdirs();
                } else {
                    File parent = targetFile.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(targetFile), 65536);
                    int count;
                    while ((count = zis.read(buffer)) != -1) {
                        bos.write(buffer, 0, count);
                    }
                    bos.close();
                    fileCount++;
                    if (fileCount % 250 == 0) {
                        currentStage = "Unpacking runtime (" + fileCount + " files)...";
                    }
                }
                zis.closeEntry();
            }
            zis.close();
            is.close();

            prefs.edit().putLong("installed_version", currentVersion).apply();
            Log.i(TAG, "Extraction complete (" + fileCount + " files).");
        }
    }

    private void deleteRecursive(File fileOrDir) {
        if (fileOrDir.isDirectory()) {
            File[] files = fileOrDir.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDir.delete();
    }

    private String getOrCreateEncryptionKey() {
        SharedPreferences prefs = getSharedPreferences("freellmapi_prefs", MODE_PRIVATE);
        String key = prefs.getString("device_encryption_key", null);
        if (key != null && key.length() == 64) {
            return key;
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        key = sb.toString();
        prefs.edit().putString("device_encryption_key", key).apply();
        return key;
    }

    private void startNodeServer() {
        try {
            killExistingNode();

            String nativeDir = getApplicationInfo().nativeLibraryDir;
            File nodeBin = new File(nativeDir, "libnode.so");
            if (!nodeBin.exists()) {
                lastErrorLine = "Missing runtime binary: " + nodeBin.getAbsolutePath();
                currentStage = "Runtime binary missing";
                Log.e(TAG, lastErrorLine);
                return;
            }
            nodeBin.setExecutable(true);

            File workingDir = new File(getFilesDir(), "app/server");
            File cacheDir = getCacheDir();
            if (!cacheDir.exists()) cacheDir.mkdirs();

            File tlsDir = new File(getFilesDir(), "app/etc/tls");
            File certsDir = new File(tlsDir, "certs");
            File enginesDir = new File(tlsDir, "engines-3");
            File modulesDir = new File(tlsDir, "ossl-modules");
            certsDir.mkdirs();
            enginesDir.mkdirs();
            modulesDir.mkdirs();

            currentStage = "Booting Node.js gateway...";
            ProcessBuilder pb = new ProcessBuilder(nodeBin.getAbsolutePath(), "dist/index.js");
            pb.directory(workingDir);
            pb.redirectErrorStream(true);

            Map<String, String> env = pb.environment();
            env.put("PORT", "3001");
            env.put("HOST", "0.0.0.0");
            env.put("NODE_ENV", "production");
            env.put("ENCRYPTION_KEY", getOrCreateEncryptionKey());
            env.put("HOME", getFilesDir().getAbsolutePath());
            env.put("TMPDIR", cacheDir.getAbsolutePath());
            env.put("SQLITE_TMPDIR", cacheDir.getAbsolutePath());
            env.put("OPENSSL_CONF", new File(tlsDir, "openssl.cnf").getAbsolutePath());
            env.put("SSL_CERT_FILE", new File(tlsDir, "cert.pem").getAbsolutePath());
            env.put("SSL_CERT_DIR", certsDir.getAbsolutePath());
            env.put("OPENSSL_ENGINES", enginesDir.getAbsolutePath());
            env.put("OPENSSL_MODULES", modulesDir.getAbsolutePath());
            env.put("FREEAPI_DB_PATH", new File(getFilesDir(), "data/freeapi.db").getAbsolutePath());
            env.put("CLIENT_DIST", new File(getFilesDir(), "app/client/dist").getAbsolutePath());
            env.put("LD_LIBRARY_PATH", nativeDir);
            env.put("PATH", nativeDir + ":/system/bin");
            env.put("SHELL", "/system/bin/sh");
            // Strip Termux/host-app LD_PRELOAD hooks - they intercept exec() and cause Node.js to stall
            env.remove("LD_PRELOAD");
            env.remove("LD_PRELOAD_PATH");
            env.remove("TERMUX_VERSION");
            env.remove("TERMUX_APP__PACKAGE_NAME");

            Log.i(TAG, "Spawning node process: " + nodeBin.getAbsolutePath() + " in " + workingDir.getAbsolutePath());
            nodeProcess = pb.start();

            updateNotification("FreeLLMAPI running on http://127.0.0.1:3001");

            BufferedReader reader = new BufferedReader(new InputStreamReader(nodeProcess.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                Log.i(TAG, "[Node] " + line);
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    if (trimmed.contains("Database initialized")) {
                        currentStage = "Database initialized, loading providers...";
                    } else if (trimmed.contains("Server running on")) {
                        currentStage = "Gateway ready, opening dashboard...";
                    } else if (trimmed.contains("Error") || trimmed.contains("CANNOT LINK") || trimmed.contains("ERR_") || trimmed.contains("Failed to start")) {
                        lastErrorLine = trimmed;
                    } else {
                        lastErrorLine = trimmed;
                    }
                }
            }

            int exitCode = nodeProcess.waitFor();
            Log.i(TAG, "Node process exited with code " + exitCode);
            if (exitCode != 0) {
                currentStage = "Server exited (code " + exitCode + ")";
            }
        } catch (Exception e) {
            Log.e(TAG, "Error executing node process", e);
            lastErrorLine = "Exec error: " + e.getMessage();
            currentStage = "Server launch error";
        } finally {
            isRunning = false;
            nodeProcess = null;
        }
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreeLLMAPI:ServerWakeLock");
            wakeLock.acquire();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "FreeLLMAPI Gateway Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Keeps the local LLM proxy service running in the background");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0
        );

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder.setContentTitle("FreeLLMAPI Mobile Version")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    @Override
    public void onDestroy() {
        killExistingNode();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
