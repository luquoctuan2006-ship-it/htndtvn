package com.example.hthngnhndintinvn;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryManager {
    private static final String PREF_NAME = "money_history_prefs";
    private static final String KEY_HISTORY = "history_list";
    private final SharedPreferences prefs;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("HH:mm - dd/MM/yyyy", Locale.getDefault());

    public HistoryManager(Context context) {
        this.prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void addHistory(String valueWithUnit, String words) {
        List<HistoryItem> list = getHistory();
        long now = System.currentTimeMillis();
        String timeStr = dateFormat.format(new Date(now));

        list.add(0, new HistoryItem(valueWithUnit, words, timeStr, now));

        // Keep max 50 recent items
        if (list.size() > 50) {
            list = list.subList(0, 50);
        }

        saveHistory(list);
    }

    public List<HistoryItem> getHistory() {
        List<HistoryItem> items = new ArrayList<>();
        String jsonStr = prefs.getString(KEY_HISTORY, "[]");
        try {
            JSONArray array = new JSONArray(jsonStr);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                items.add(new HistoryItem(
                        obj.getString("value"),
                        obj.getString("words"),
                        obj.getString("time"),
                        obj.optLong("timestamp", 0)
                ));
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return items;
    }

    public void clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply();
    }

    private void saveHistory(List<HistoryItem> items) {
        JSONArray array = new JSONArray();
        for (HistoryItem item : items) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("value", item.getValueWithUnit());
                obj.put("words", item.getWords());
                obj.put("time", item.getTimeString());
                obj.put("timestamp", item.getTimestamp());
                array.put(obj);
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply();
    }
}