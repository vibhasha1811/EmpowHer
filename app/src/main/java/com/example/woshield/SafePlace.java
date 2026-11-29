package com.example.woshield;

/**
 * Represents a verified or seeded safe location stored under Firebase Realtime Database "SafePlaces".
 */
public class SafePlace {
    private String id;
    private String name;
    private String category;
    private String address;
    private double latitude;
    private double longitude;
    private String notes;
    private long timestamp;

    public SafePlace() {
        // Required empty constructor for Firebase deserialization.
    }

    public SafePlace(
            String id,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            String notes,
            long timestamp) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.notes = notes;
        this.timestamp = timestamp;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
}
