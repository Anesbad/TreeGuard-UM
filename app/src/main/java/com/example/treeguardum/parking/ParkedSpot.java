package com.example.treeguardum.parking;

public class ParkedSpot {

    private String id;
    private String userId;

    private double latitude;
    private double longitude;

    private long parkedAt;
    private long expiresAt;

    private boolean cleared;

    public ParkedSpot(
            String id,
            String userId,
            double latitude,
            double longitude,
            long parkedAt,
            long expiresAt) {

        this.id = id;
        this.userId = userId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.parkedAt = parkedAt;
        this.expiresAt = expiresAt;
        this.cleared = false;
    }

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public long getParkedAt() { 
        return parkedAt;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public boolean isCleared() {
        return cleared;
    }

    public void clear() {
        cleared = true;
    }

    public boolean isExpired() {
        return expiresAt <= 0
                || System.currentTimeMillis() >= expiresAt;
    }

    public boolean isActive() {
        return !cleared && !isExpired();
    }
}