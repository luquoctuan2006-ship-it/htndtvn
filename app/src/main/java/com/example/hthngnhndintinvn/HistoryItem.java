package com.example.hthngnhndintinvn;

public class HistoryItem {
    private final String valueWithUnit;
    private final String words;
    private final String timeString;
    private final long timestamp;

    public HistoryItem(String valueWithUnit, String words, String timeString, long timestamp) {
        this.valueWithUnit = valueWithUnit;
        this.words = words;
        this.timeString = timeString;
        this.timestamp = timestamp;
    }

    public String getValueWithUnit() {
        return valueWithUnit;
    }

    public String getWords() {
        return words;
    }

    public String getTimeString() {
        return timeString;
    }

    public long getTimestamp() {
        return timestamp;
    }
}