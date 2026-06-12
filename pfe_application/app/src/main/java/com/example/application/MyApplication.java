package com.example.application;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/**
 * Global Application class.
 *
 *  1. Forces the SCADA dark theme by disabling Android's automatic DayNight
 *     mode switching (prevents the black-screen bug on dark-mode devices).
 *
 *  2. Schedules the background WaterQualityWorker to run every 15 minutes.
 *     Uses KEEP policy so a running schedule is not reset on app restart.
 */
public class MyApplication extends Application {

    private static final String WORK_TAG = "water_quality_monitor";

    @Override
    public void onCreate() {
        // ── 1. Lock to light (SCADA dark) theme before any Activity starts ───
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);

        super.onCreate();

        // ── 2. Ensure notification channels exist ─────────────────────────────
        NotificationHelper.createNotificationChannels(this);

        // ── 3. Schedule periodic background quality check ─────────────────────
        scheduleWaterQualityWorker();
    }

    private void scheduleWaterQualityWorker() {
        PeriodicWorkRequest workRequest =
                new PeriodicWorkRequest.Builder(
                        WaterQualityWorker.class,
                        15, TimeUnit.MINUTES      // minimum interval allowed by WorkManager
                )
                .addTag(WORK_TAG)
                .build();

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                WORK_TAG,
                ExistingPeriodicWorkPolicy.KEEP,  // don't reset timer on app re-launch
                workRequest
        );
    }
}
