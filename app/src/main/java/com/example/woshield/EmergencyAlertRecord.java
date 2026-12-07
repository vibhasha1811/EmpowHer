package com.example.woshield;

import com.google.gson.Gson;

/**
 * Represents a queued or active emergency SOS alert stored encrypted locally before dispatch.
 */
public class EmergencyAlertRecord {
    public String alertId;
    public String ackToken;
    public String header;
    public String reason;
    public String details;
    public double latitude;
    public double longitude;
    public boolean hasLocation;
    public String audioUrl;
    public long createdAtMs;
    public long expiresAtMs;
    public int retryAttempt;
    public long nextRetryAtMs;
    public boolean cloudSynced;
    public boolean smsDispatched;
    public boolean acknowledged;
    public int escalationLevel;

    public EmergencyAlertRecord() {
    }

    public String toJson() {
        return new Gson().toJson(this);
    }

    public static EmergencyAlertRecord fromJson(String json) {
        return new Gson().fromJson(json, EmergencyAlertRecord.class);
    }
}
