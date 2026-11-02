/*
 * Copyright (C) 2025-2026 AxionOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.wm;

import android.app.ActivityManager;
import android.app.IActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Slog;

import java.util.function.Supplier;

import lineageos.health.HealthInterface;

class GameStateDispatcher {
    private static final String TAG = "GameStateDispatcher";
    static final long GAME_VISIBILITY_GRACE_MS = 300;
    static final long SESSION_RETRY_DELAY_MS = 1000;
    private static final String GAME_SPACE_PACKAGE = "io.chaldeaprjkt.gamespace";
    private static final String GAME_SPACE_SESSION_SERVICE =
            "io.chaldeaprjkt.gamespace.gamebar.SessionService";
    private static final ComponentName GAME_SPACE_SESSION_COMPONENT =
            new ComponentName(GAME_SPACE_PACKAGE, GAME_SPACE_SESSION_SERVICE);
    private static final String ACTION_GAME_START = "game_start";
    // Ordered commands on the started/bound service: visibility only hides UI;
    // suspend releases effects without unbinding, resume retains choices, end tears down.
    // Commands identify the task/process incarnation; the binding selects the session user.
    private static final String ACTION_GAME_SUSPEND = "game_suspend";
    private static final String ACTION_GAME_RESUME = "game_resume";
    private static final String ACTION_GAME_END = "game_end";
    private static final String ACTION_GAME_VISIBILITY = "game_visibility";
    private static final String EXTRA_GAME_VISIBLE = "game_visible";
    private static final String EXTRA_PACKAGE_NAME = "package_name";
    private static final String KEY_GAMING_MODE_ACTIVE = "ax_gaming_mode_active";
    private static final String KEY_BYPASS_CHARGE_ENABLED = "bypass_charge_enabled";
    private static final String KEY_POWER_MODE_PERF_BY_USER = "power_mode_perf_by_user";
    private static final String KEY_POWER_MODE_PERF = "persist.sys.power_mode_perf";
    private static final String EXTRA_BYPASS_CHARGE_ACTIVE = "bypass_charge_active";

    private final Context mContext;
    private final IActivityManager mActivityManager;

    private final Handler mHandler;
    private final Supplier<HealthInterface> mHealth;
    private ServiceConnection mSessionConnection;
    private String mGamePackage;
    private int mGameUserId = UserHandle.USER_SYSTEM;
    private int mGameTaskId = -1;
    private int mGamePid;
    private boolean mGameVisible;
    private boolean mGameUiVisible;
    private boolean mSessionReady;
    private boolean mBypassChargeActive;
    private boolean mInitialized;
    private Runnable mPendingGameHidden;
    private boolean mSessionRetryPending;
    private final Runnable mRetryGameSession = () -> {
        mSessionRetryPending = false;
        startGameSession();
    };

    GameStateDispatcher(Context context, Handler handler) {
        this(context, handler, ActivityManager.getService(),
                () -> HealthInterface.getInstance(context));
    }

    GameStateDispatcher(Context context, Handler handler, IActivityManager activityManager,
            Supplier<HealthInterface> health) {
        mContext = context;
        mHandler = handler;
        mActivityManager = activityManager;
        mHealth = health;
    }

    void initialize() {
        if (mInitialized || !mHealth.get().isBypassChargingSupported()) {
            return;
        }
        // Release any bypass left by an interrupted session before accepting new requests.
        if (!setGameBypass(false)) {
            mHandler.postDelayed(this::initialize, 1000);
            return;
        }
        mInitialized = true;
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(KEY_BYPASS_CHARGE_ENABLED), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        updateBypassCharge();
                    }
                }, UserHandle.USER_ALL);
        updateBypassCharge();
    }

    void setSessionIdentity(int taskId, int pid) {
        mGameTaskId = taskId;
        mGamePid = pid;
    }

    void dispatchGameState(boolean active, String packageName) {
        cancelPendingGameHidden();
        Settings.Secure.putIntForUser(mContext.getContentResolver(), KEY_GAMING_MODE_ACTIVE,
                active ? 1 : 0, active ? ActivityManager.getCurrentUser() : mGameUserId);
        mGameVisible = active;
        if (active) {
            mGameUiVisible = true;
            mGamePackage = packageName;
            mGameUserId = ActivityManager.getCurrentUser();
            startGameSession();
        } else {
            setGameUiVisible(false);
            updateBypassCharge();
            sendSessionCommand(ACTION_GAME_END);
            stopGameSession();
            mGamePackage = null;
        }
    }

    void suspendGameSession() {
        cancelPendingGameHidden();
        mGameVisible = false;
        cancelGameSessionRetry();
        setGameUiVisible(false);
        updateBypassCharge();
        sendSessionCommand(ACTION_GAME_SUSPEND);
        Settings.Secure.putIntForUser(mContext.getContentResolver(), KEY_GAMING_MODE_ACTIVE,
                0, mGameUserId);
    }

    void resumeGameSession() {
        mGameVisible = true;
        sendSessionCommand(ACTION_GAME_RESUME);
        Settings.Secure.putIntForUser(mContext.getContentResolver(), KEY_GAMING_MODE_ACTIVE,
                1, mGameUserId);
        startGameSession();
        updateBypassCharge();
    }

    void turnOffGestureLock() {
        sendSessionCommand("game_gesture_lock_off");
    }

    private void sendSessionCommand(String action) {
        if (mGamePackage == null) return;
        final Intent intent = new Intent(action).setComponent(GAME_SPACE_SESSION_COMPONENT)
                .putExtra(EXTRA_PACKAGE_NAME, mGamePackage)
                .putExtra("game_task_id", mGameTaskId)
                .putExtra("game_process_id", mGamePid);
        try {
            mActivityManager.startService(null, intent, null, false,
                    mContext.getOpPackageName(), mContext.getAttributionTag(), mGameUserId);
        } catch (RemoteException | RuntimeException e) {
            Slog.w(TAG, "Failed to update GameSpace session", e);
        }
    }

    void endPolicySession() {
        cancelPendingGameHidden();
        mGameVisible = false;
    }

    void setGameVisible(boolean visible, Runnable onHidden) {
        setGameUiVisible(visible);
        if (visible) {
            cancelPendingGameHidden();
            mGameVisible = true;
            updateBypassCharge();
        } else if (mGameVisible && mPendingGameHidden == null) {
            // Keep the session and its bypass state through short transitions.
            // Repeated hidden notifications must not extend the deadline.
            mPendingGameHidden = () -> {
                mPendingGameHidden = null;
                mGameVisible = false;
                updateBypassCharge();
                onHidden.run();
            };
            mHandler.postDelayed(mPendingGameHidden, GAME_VISIBILITY_GRACE_MS);
        }
    }

    private void setGameUiVisible(boolean visible) {
        if (mGameUiVisible == visible) {
            return;
        }
        mGameUiVisible = visible;
        if (mGamePackage == null || mGameUserId != ActivityManager.getCurrentUser()) {
            return;
        }
        // Use the same ordered service-start channel without ending the session grace.
        final Intent intent = new Intent(ACTION_GAME_VISIBILITY)
                .setComponent(GAME_SPACE_SESSION_COMPONENT)
                .putExtra(EXTRA_PACKAGE_NAME, mGamePackage)
                .putExtra("game_task_id", mGameTaskId)
                .putExtra("game_process_id", mGamePid)
                .putExtra(EXTRA_GAME_VISIBLE, visible);
        try {
            mActivityManager.startService(null, intent, null, false,
                    mContext.getOpPackageName(), mContext.getAttributionTag(), mGameUserId);
        } catch (RemoteException | RuntimeException e) {
            Slog.w(TAG, "Failed to update GameSpace UI visibility", e);
        }
    }

    private void cancelPendingGameHidden() {
        if (mPendingGameHidden != null) {
            mHandler.removeCallbacks(mPendingGameHidden);
            mPendingGameHidden = null;
        }
    }

    void boostGame(boolean enable) {
        final int perfByUser = Settings.System.getIntForUser(mContext.getContentResolver(),
                KEY_POWER_MODE_PERF_BY_USER, 0, UserHandle.USER_CURRENT);
        if (perfByUser == 1) {
            return;
        }

        Settings.System.putIntForUser(mContext.getContentResolver(), KEY_POWER_MODE_PERF,
                enable ? 1 : 0, UserHandle.USER_CURRENT);
        SystemProperties.set(KEY_POWER_MODE_PERF, enable ? "1" : "0");
    }

    private Intent gameSessionIntent() {
        return new Intent(ACTION_GAME_START)
                .setComponent(GAME_SPACE_SESSION_COMPONENT)
                .putExtra(EXTRA_PACKAGE_NAME, mGamePackage)
                .putExtra("game_task_id", mGameTaskId)
                .putExtra("game_process_id", mGamePid)
                .putExtra(EXTRA_GAME_VISIBLE, mGameUiVisible)
                .putExtra(EXTRA_BYPASS_CHARGE_ACTIVE, mBypassChargeActive);
    }

    void ensureGameSession(String packageName, int userId, boolean restart) {
        if (!mGameVisible || mGamePackage == null || !mGamePackage.equals(packageName)
                || mGameUserId != userId || userId != ActivityManager.getCurrentUser()) {
            return;
        }
        if (restart) {
            // A stale record in AMS can hold a new start request indefinitely.
            // Clear its session binding, leaving the separate query service bound.
            final boolean stopped = stopGameSession();
            updateBypassCharge();
            if (!stopped) {
                return;
            }
        }
        startGameSession();
    }

    private void startGameSession() {
        if (mGamePackage == null || !mGameVisible
                || mGameUserId != ActivityManager.getCurrentUser()) {
            return;
        }
        try {
            final ComponentName result = mActivityManager.startService(null,
                    gameSessionIntent(), null, false, mContext.getOpPackageName(),
                    mContext.getAttributionTag(), mGameUserId);
            if (!GAME_SPACE_SESSION_COMPONENT.equals(result)) {
                Slog.w(TAG, "GameSpace session start was not accepted: " + result);
                scheduleGameSessionRetry();
                return;
            }
            if (mSessionConnection != null) {
                scheduleGameSessionRetry();
                updateBypassCharge();
                return;
            }
            final ServiceConnection connection = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder service) {
                    if (mSessionConnection != this) {
                        return;
                    }
                    cancelGameSessionRetry();
                    mSessionReady = true;
                    updateGestureBinding();
                    updateBypassCharge();
                    if (!mGameVisible) sendSessionCommand(ACTION_GAME_SUSPEND);
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    if (mSessionConnection != this) {
                        return;
                    }
                    mSessionReady = false;
                    updateGestureBinding();
                    updateBypassCharge();
                    // Keep a reconnectable binding; START_NOT_STICKY still needs a start request.
                    scheduleGameSessionRetry();
                }

                @Override
                public void onBindingDied(ComponentName name) {
                    if (mSessionConnection != this) {
                        return;
                    }
                    clearSessionConnection();
                    updateBypassCharge();
                    scheduleGameSessionRetry();
                }

                @Override
                public void onNullBinding(ComponentName name) {
                    onBindingDied(name);
                }
            };
            mSessionConnection = connection;
            // The retained binding must also recreate a killed session service.
            if (!mContext.bindServiceAsUser(gameSessionIntent(), connection, Context.BIND_AUTO_CREATE,
                    mHandler, UserHandle.of(mGameUserId))) {
                mSessionConnection = null;
            }
            scheduleGameSessionRetry();
        } catch (RemoteException | RuntimeException e) {
            clearSessionConnection();
            updateBypassCharge();
            scheduleGameSessionRetry();
            Slog.w(TAG, "Failed to start GameSpace session", e);
        }
    }

    private void scheduleGameSessionRetry() {
        if (!mSessionReady && !mSessionRetryPending && mGameVisible && mGamePackage != null
                && mGameUserId == ActivityManager.getCurrentUser()) {
            mSessionRetryPending = true;
            mHandler.postDelayed(mRetryGameSession, SESSION_RETRY_DELAY_MS);
        }
    }

    private void cancelGameSessionRetry() {
        mHandler.removeCallbacks(mRetryGameSession);
        mSessionRetryPending = false;
    }

    private void updateGestureBinding() {
        final GameGestureLockController lock = GameGestureLockController.get();
        if (lock != null) lock.setBindingAlive(mSessionReady);
    }

    private void clearSessionConnection() {
        mSessionReady = false;
        updateGestureBinding();
        final ServiceConnection connection = mSessionConnection;
        mSessionConnection = null;
        if (connection != null) {
            try {
                mContext.unbindService(connection);
            } catch (IllegalArgumentException e) {
                Slog.w(TAG, "Failed to unbind GameSpace session", e);
            }
        }
    }

    private boolean stopGameSession() {
        cancelGameSessionRetry();
        clearSessionConnection();
        final Intent intent = new Intent().setComponent(GAME_SPACE_SESSION_COMPONENT);
        try {
            final int result = mActivityManager.stopService(null, intent, null, mGameUserId);
            if (result < 0) {
                Slog.w(TAG, "GameSpace session stop was denied for user " + mGameUserId);
                return false;
            }
            return true;
        } catch (RemoteException | RuntimeException e) {
            Slog.w(TAG, "Failed to stop GameSpace session", e);
            return false;
        }
    }

    private void updateBypassCharge() {
        if (!mInitialized) {
            return;
        }
        final boolean active = mGameVisible && mSessionReady
                && mGameUserId == ActivityManager.getCurrentUser() && bypassChargeEnabled();
        if (active == mBypassChargeActive) {
            return;
        }
        if (!setGameBypass(active)) {
            mHandler.postDelayed(this::updateBypassCharge, 1000);
            return;
        }
        mBypassChargeActive = active;
        if (mSessionReady && mGamePackage != null) {
            // Reuse the session command to acknowledge a successfully applied request.
            startGameSession();
        }
    }

    private boolean bypassChargeEnabled() {
        return Settings.System.getIntForUser(mContext.getContentResolver(),
                KEY_BYPASS_CHARGE_ENABLED, 0, mGameUserId) == 1;
    }

    private boolean setGameBypass(boolean active) {
        try {
            // The health service leaves the user's charging control settings alone.
            return mHealth.get().setGameBypassChargingEnabled(active);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to set charging bypass", e);
            return false;
        }
    }
}
