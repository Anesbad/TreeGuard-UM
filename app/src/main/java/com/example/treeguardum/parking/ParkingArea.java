package com.example.treeguardum.parking;

public class ParkingArea {

    private String id;
    private String name;
    private double latitude;
    private double longitude;

    public ParkingArea(
            String id,
            String name,
            double latitude,
            double longitude) {

        this.id = id;
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }
}