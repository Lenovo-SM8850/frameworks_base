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

import android.app.GameManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

class GameListManager {
    interface GameListChangeListener {
        void onGameListChanged();
    }

    private static final String GAME_LIST_KEY = "gamespace_game_list";
    private static final String DENIED_LIST_KEY = "gamespace_denied_list";
    private static final String PERF_MODE_VALUE = "2";
    private static final String DEFAULT_GAME_MODE_KEY = "gamespace_default_game_mode";

    private final Context mContext;
    private final Map<String, String> mGameList = Collections.synchronizedMap(new HashMap<>());
    private final List<GameListChangeListener> mListeners = new ArrayList<>();

    private final Set<String> mDeniedList =
            Collections.synchronizedSet(new HashSet<>());
    // Only lists for the foreground user are cached. Changes run on the GameSpace handler.
    private int mUserId = UserHandle.USER_NULL;

    GameListManager(Context context) {
        mContext = context;
    }

    void setUser(int userId) {
        mUserId = userId;
        loadDeniedList(userId);
        loadGameList(userId);
    }

    private void loadGameList(int userId) {
        final String raw = Settings.System.getStringForUser(mContext.getContentResolver(),
                GAME_LIST_KEY, userId);
        final Map<String, String> parsed = parseGameList(raw);
        synchronized (mGameList) {
            mGameList.clear();
            mGameList.putAll(parsed);
        }
        notifyListeners();
    }

    private void loadDeniedList(int userId) {
        final Set<String> parsed = readDeniedList(userId);
        synchronized (mDeniedList) {
            mDeniedList.clear();
            mDeniedList.addAll(parsed);
        }
    }

    private Set<String> readDeniedList(int userId) {
        return parseDeniedList(Settings.System.getStringForUser(mContext.getContentResolver(),
                DENIED_LIST_KEY, userId));
    }

    private Set<String> parseDeniedList(String raw) {
        Set<String> set = new HashSet<>();
        if (raw == null || raw.isEmpty()) return set;
        for (String pkg : raw.split(";")) {
            String trimmed = pkg.trim();
            if (!trimmed.isEmpty() && trimmed.matches("[a-zA-Z0-9_.]+")) {
                set.add(trimmed);
            }
        }
        return set;
    }

    private void writeDeniedList() {
        StringBuilder sb = new StringBuilder();
        synchronized (mDeniedList) {
            for (String pkg : mDeniedList) {
                if (sb.length() > 0) sb.append(';');
                sb.append(pkg);
            }
        }
        Settings.System.putStringForUser(mContext.getContentResolver(),
                DENIED_LIST_KEY, sb.toString(), mUserId);
    }

    boolean isDenied(String packageName) {
        synchronized (mDeniedList) {
            return mDeniedList.contains(packageName);
        }
    }

    void addDenied(String packageName) {
        synchronized (mDeniedList) {
            if (!mDeniedList.add(packageName)) return;
        }
        writeDeniedList();
    }

    void removeDenied(String packageName) {
        synchronized (mDeniedList) {
            if (!mDeniedList.remove(packageName)) return;
        }
        writeDeniedList();
    }

    boolean isGame(String packageName) {
        synchronized (mGameList) {
            return mGameList.containsKey(packageName);
        }
    }

    boolean isGameInPerfMode(String packageName) {
        synchronized (mGameList) {
            return PERF_MODE_VALUE.equals(mGameList.get(packageName));
        }
    }

    void registerGameListObserver(Handler handler) {
        final Uri games = Settings.System.getUriFor(GAME_LIST_KEY);
        final Uri denied = Settings.System.getUriFor(DENIED_LIST_KEY);
        final ContentObserver observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange, Collection<Uri> uris, int flags, int userId) {
                if (userId != mUserId) return;
                if (uris.contains(denied)) loadDeniedList(userId);
                if (uris.contains(games)) loadGameList(userId);
            }
        };
        final ContentResolver resolver = mContext.getContentResolver();
        resolver.registerContentObserver(games, false, observer, UserHandle.USER_ALL);
        resolver.registerContentObserver(denied, false, observer, UserHandle.USER_ALL);
    }

    void addGame(String packageName, int userId) {
        updateGameList(packageName, userId, true);
    }

    void removeGame(String packageName, int userId) {
        updateGameList(packageName, userId, false);
    }

    void addListener(GameListChangeListener listener) {
        synchronized (mListeners) {
            mListeners.add(listener);
        }
    }

    private void updateGameList(String packageName, int userId, boolean add) {
        final ContentResolver resolver = mContext.getContentResolver();
        final Map<String, String> gameMap = parseGameList(
                Settings.System.getStringForUser(resolver, GAME_LIST_KEY, userId));

        if (add) {
            if (gameMap.containsKey(packageName) || readDeniedList(userId).contains(packageName)) {
                return;
            }
            int defaultMode = Settings.Secure.getIntForUser(resolver, DEFAULT_GAME_MODE_KEY,
                    GameManager.GAME_MODE_STANDARD, userId);
            if (defaultMode < 0 || defaultMode > GameManager.GAME_MODE_BATTERY) {
                defaultMode = GameManager.GAME_MODE_STANDARD;
            }
            gameMap.put(packageName, Integer.toString(defaultMode));
        } else if (gameMap.remove(packageName) == null) {
            return;
        }

        if (!Settings.System.putStringForUser(resolver, GAME_LIST_KEY, formatGameList(gameMap),
                userId) || userId != mUserId) {
            return;
        }
        synchronized (mGameList) {
            if (add) {
                mGameList.put(packageName, gameMap.get(packageName));
            } else {
                mGameList.remove(packageName);
            }
        }
        notifyListeners();
    }

    private Map<String, String> parseGameList(String raw) {
        final Map<String, String> gameMap = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return gameMap;
        }

        for (String entry : raw.split(";")) {
            final String[] parts = entry.split("=", 2);
            if (parts.length == 2
                    && parts[0].matches("[a-zA-Z0-9_.]+")
                    && parts[1].matches("\\d+")) {
                gameMap.put(parts[0].trim(), parts[1].trim());
            }
        }
        return gameMap;
    }

    private String formatGameList(Map<String, String> gameMap) {
        final StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> entry : gameMap.entrySet()) {
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return builder.toString();
    }

    private void notifyListeners() {
        synchronized (mListeners) {
            for (GameListChangeListener listener : mListeners) {
                listener.onGameListChanged();
            }
        }
    }
}
