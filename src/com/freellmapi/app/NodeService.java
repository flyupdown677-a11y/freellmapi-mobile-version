package com.freellmapi.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class NodeService extends Service {
    public static final String ACTION_RESTART = "com.freellmapi.app.ACTION_RESTART";
    private static final String TAG = "FreeLLMAPI-Service";
    private static final String CHANNEL_ID = "freellmapi_service_channel";
    private static final int NOTIFICATION_ID = 3001;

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
            killExistingNode();
            isRunning = false;
        }

        if (!isRunning || nodeProcess == null) {
            isRunning = true;
            processThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ensureAppAssetsExtracted();
                        startNodeServer();
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to run Node server", e);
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

            // Also kill any orphaned libnode.so processes owned by this user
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
            Log.i(TAG, "Extracting server-bundle.zip to " + appDir.getAbsolutePath());
            if (appDir.exists()) {
                deleteRecursive(appDir);
            }
            appDir.mkdirs();

            InputStream is = getAssets().open("server-bundle.zip");
            ZipInputStream zis = new ZipInputStream(is);
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                File targetFile = new File(appDir, entry.getName());
                if (entry.isDirectory()) {
                    targetFile.mkdirs();
                } else {
                    File parent = targetFile.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    FileOutputStream fos = new FileOutputStream(targetFile);
                    int count;
                    while ((count = zis.read(buffer)) != -1) {
                        fos.write(buffer, 0, count);
                    }
                    fos.close();
                }
                zis.closeEntry();
            }
            zis.close();
            is.close();

            prefs.edit().putLong("installed_version", currentVersion).apply();
            Log.i(TAG, "Extraction complete.");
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

    private void startNodeServer() {
        try {
            killExistingNode();

            String nativeDir = getApplicationInfo().nativeLibraryDir;
            File nodeBin = new File(nativeDir, "libnode.so");
            if (!nodeBin.exists()) {
                Log.e(TAG, "libnode.so not found at: " + nodeBin.getAbsolutePath());
                return;
            }
            nodeBin.setExecutable(true);

            File workingDir = new File(getFilesDir(), "app/server");
            ProcessBuilder pb = new ProcessBuilder(nodeBin.getAbsolutePath(), "dist/index.js");
            pb.directory(workingDir);

            // CRITICAL FIX: Merge stderr into stdout so pipe buffers never fill up and deadlock!
            pb.redirectErrorStream(true);

            Map<String, String> env = pb.environment();
            env.put("PORT", "3001");
            env.put("HOST", "0.0.0.0");
            env.put("NODE_ENV", "production");
            env.put("HOME", getFilesDir().getAbsolutePath());
            env.put("FREEAPI_DB_PATH", new File(getFilesDir(), "freeapi.db").getAbsolutePath());
            env.put("CLIENT_DIST", new File(getFilesDir(), "app/client/dist").getAbsolutePath());
            env.put("LD_LIBRARY_PATH", nativeDir);
            env.put("PATH", nativeDir + ":/system/bin");

            Log.i(TAG, "Spawning node process: " + nodeBin.getAbsolutePath() + " in " + workingDir.getAbsolutePath());
            nodeProcess = pb.start();

            updateNotification("FreeLLMAPI running on http://127.0.0.1:3001");

            // Continuously drain stdout and stderr (merged) in real time
            BufferedReader reader = new BufferedReader(new InputStreamReader(nodeProcess.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                Log.i(TAG, "[Node] " + line);
            }

            int exitCode = nodeProcess.waitFor();
            Log.i(TAG, "Node process exited with code " + exitCode);
        } catch (Exception e) {
            Log.e(TAG, "Error executing node process", e);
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

        return builder.setContentTitle("FreeLLMAPI Mobile")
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
