package com.mobiweb.addon;

import android.content.Context;
import android.content.SharedPreferences;

public final class SettingsStore {
    private static final String PREF_NAME = "mobiweb_prefs";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_MODEL_ID = "model_id";
    private static final String KEY_TAVILY_KEY = "tavily_key";
    private static final String KEY_MAX_RESULTS = "max_results";
    private static final String KEY_WEB_ENABLED = "web_enabled";

    public static final String DEFAULT_BASE_URL = "http://127.0.0.1:8765/v1";
    public static final int DEFAULT_MAX_RESULTS = 3;

    private final SharedPreferences prefs;

    public SettingsStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        String url = prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
        if (url == null || url.trim().isEmpty()) {
            return DEFAULT_BASE_URL;
        }
        return normalizeBaseUrl(url);
    }

    public void setBaseUrl(String baseUrl) {
        prefs.edit().putString(KEY_BASE_URL, normalizeBaseUrl(baseUrl)).apply();
    }

    public String getModelId() {
        String id = prefs.getString(KEY_MODEL_ID, "");
        return id == null ? "" : id.trim();
    }

    public void setModelId(String modelId) {
        prefs.edit().putString(KEY_MODEL_ID, modelId == null ? "" : modelId.trim()).apply();
    }

    public String getTavilyKey() {
        String key = prefs.getString(KEY_TAVILY_KEY, "");
        return key == null ? "" : key.trim();
    }

    public void setTavilyKey(String key) {
        prefs.edit().putString(KEY_TAVILY_KEY, key == null ? "" : key.trim()).apply();
    }

    public int getMaxResults() {
        int val = prefs.getInt(KEY_MAX_RESULTS, DEFAULT_MAX_RESULTS);
        return Math.max(1, Math.min(5, val));
    }

    public void setMaxResults(int maxResults) {
        int clamped = Math.max(1, Math.min(5, maxResults));
        prefs.edit().putInt(KEY_MAX_RESULTS, clamped).apply();
    }

    public boolean isWebEnabled() {
        return prefs.getBoolean(KEY_WEB_ENABLED, true);
    }

    public void setWebEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_WEB_ENABLED, enabled).apply();
    }

    public static String normalizeBaseUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_BASE_URL;
        }
        String u = raw.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "http://" + u;
        }
        return u;
    }
}
