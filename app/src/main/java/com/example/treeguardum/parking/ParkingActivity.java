
package com.example.treeguardum.parking;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.treeguardum.R;
import com.example.treeguardum.core.AppContainer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.DateFormat;
import java.util.Date;

public class ParkingActivity extends AppCompatActivity {

    private static final int LOCATION_PERMISSION_REQUEST = 100;
    private static final int MAX_SAVED_AREAS = 3;

    private static final long PARKING_DURATION_MS =
            12 * 60 * 60 * 1000L;

    private static final long LOCATION_TIMEOUT_MS = 20000L;

    private TextView parkedStatus;
    private TextView emptyParkingMessage;

    private Button parkHereButton;
    private Button addParkingAreaButton;
    private Button clearParkingButton;

    private LinearLayout parkingAreaList;

    private final ArrayList<ParkingArea> parkingAreas = new ArrayList<>();

    private SharedPreferences preferences;

    private LocationManager locationManager;
    private LocationListener pendingLocationListener;

    private final Handler locationHandler =
            new Handler(Looper.getMainLooper());

    private Runnable locationTimeoutRunnable;
    private Runnable parkingExpiryRunnable;

    private boolean locationRequestPending = false;

    private long parkedAt;
    private long expiresAt;

    private ParkedSpot currentParkedSpot;

    private String activeUserId;

    private interface LocationCallback {
        void onLocationReceived(Location location);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_parking);
        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.parking_root), (view, insets) -> {
                    Insets bars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars());
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                    return insets;
                });

        preferences = getSharedPreferences(
                "TreeGuardParking",
                MODE_PRIVATE
        );

        parkedStatus = findViewById(R.id.parkedStatus);
        emptyParkingMessage = findViewById(R.id.emptyParkingMessage);

        parkHereButton = findViewById(R.id.parkHereButton);
        addParkingAreaButton = findViewById(R.id.addParkingAreaButton);
        clearParkingButton = findViewById(R.id.clearParkingButton);

        parkingAreaList = findViewById(R.id.parkingAreaList);

        activeUserId = getCurrentUserId();

        loadParkingAreas();
        displayParkingAreas();
        restoreParkingStatus();

        parkHereButton.setOnClickListener(
                view -> showParkingConsent()
        );

        clearParkingButton.setOnClickListener(
                view -> clearParkingStatus()
        );

        addParkingAreaButton.setOnClickListener(
                view -> showAddParkingAreaDialog()
        );
    }

    @Override
    protected void onResume() {
        super.onResume();

        String currentUserId = getCurrentUserId();

        if (activeUserId == null
                ? currentUserId != null
                : !activeUserId.equals(currentUserId)) {

            finishLocationRequest();
            cancelParkingExpiry();

            activeUserId = currentUserId;

            currentParkedSpot = null;
            parkedAt = 0;
            expiresAt = 0;

            loadParkingAreas();
            displayParkingAreas();
            restoreParkingStatus();
        }
    }

    private String getCurrentUserId() {
        return AppContainer.getInstance()
                .getSessionProvider()
                .cachedUid();
    }

    private boolean isSignedIn() {
        String userId = getCurrentUserId();

        return userId != null && !userId.trim().isEmpty();
    }

    private String getSavedAreasKey() {
        String userId = getCurrentUserId();

        if (userId == null || userId.trim().isEmpty()) {
            return null;
        }

        return "saved_areas_" + userId;
    }

    private String getParkingStatusKey(String userId, String suffix) {
        return "parking_status_" + userId + "_" + suffix;
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(
                Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationPermissionIfNeeded() {
        if (!hasLocationPermission()) {
            requestPermissions(
                    new String[]{
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                    },
                    LOCATION_PERMISSION_REQUEST
            );
        }
    }

    // ==================================================
    // FR5.2 - PARKING STATUS
    // ==================================================

    private void restoreParkingStatus() {
        String userId = getCurrentUserId();

        if (userId == null || userId.trim().isEmpty()) {
            currentParkedSpot = null;
            parkedStatus.setText(
                    "You are not currently marked as parked."
            );
            return;
        }

        parkedAt = preferences.getLong(
                getParkingStatusKey(userId, "parked_at"), 0
        );

        expiresAt = preferences.getLong(
                getParkingStatusKey(userId, "expires_at"), 0
        );

        if (parkedAt <= 0
                || expiresAt <= System.currentTimeMillis()) {

            removeSavedParkingStatus(userId);

            currentParkedSpot = null;

            parkedStatus.setText(
                    "You are not currently marked as parked."
            );
            return;
        }

        try {
            double latitude = Double.parseDouble(
                    preferences.getString(
                            getParkingStatusKey(userId, "latitude"),
                            "0.0"
                    )
            );

            double longitude = Double.parseDouble(
                    preferences.getString(
                            getParkingStatusKey(userId, "longitude"),
                            "0.0"
                    )
            );

            if (!isValidCoordinates(latitude, longitude)) {
                removeSavedParkingStatus(userId);
                currentParkedSpot = null;
                parkedStatus.setText(
                        "You are not currently marked as parked."
                );
                return;
            }

            currentParkedSpot = new ParkedSpot(
                    String.valueOf(parkedAt),
                    userId,
                    latitude,
                    longitude,
                    parkedAt,
                    expiresAt
            );

            showParkedStatus();

            scheduleParkingExpiry();

        } catch (NumberFormatException e) {
            removeSavedParkingStatus(userId);
            currentParkedSpot = null;

            parkedStatus.setText(
                    "You are not currently marked as parked."
            );
        }
    }

    private void showParkingConsent() {
        if (!isSignedIn()) {
            showToast("Please sign in first.");
            return;
        }

        if (locationRequestPending) {
            showToast("Your location is already being requested.");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Confirm Parking Status")
                .setMessage(
                        "TreeGuard uses your parking location only to alert "
                                + "you about tree hazards nearby. Other users "
                                + "cannot see it. It expires after 12 hours "
                                + "and you can clear it at any time."
                )
                .setPositiveButton("I Agree", (dialog, which) -> {

                    if (!hasLocationPermission()) {
                        requestLocationPermissionIfNeeded();
                        showToast(
                                "Please grant location permission first."
                        );
                        return;
                    }

                    startParkingLocationRequest();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startParkingLocationRequest() {
        requestFreshLocation(location -> {

            String userId = getCurrentUserId();

            if (userId == null || !userId.equals(activeUserId)) {
                showToast("Please sign in again.");
                return;
            }

            parkedAt = System.currentTimeMillis();
            expiresAt = parkedAt + PARKING_DURATION_MS;

            double latitude = location.getLatitude();
            double longitude = location.getLongitude();

            currentParkedSpot = new ParkedSpot(
                    String.valueOf(parkedAt),
                    userId,
                    latitude,
                    longitude,
                    parkedAt,
                    expiresAt
            );

            preferences.edit()
                    .putLong(
                            getParkingStatusKey(userId, "parked_at"),
                            parkedAt
                    )
                    .putLong(
                            getParkingStatusKey(userId, "expires_at"),
                            expiresAt
                    )
                    .putString(
                            getParkingStatusKey(userId, "latitude"),
                            String.valueOf(latitude)
                    )
                    .putString(
                            getParkingStatusKey(userId, "longitude"),
                            String.valueOf(longitude)
                    )
                    .apply();

            showParkedStatus();

            scheduleParkingExpiry();

            showToast("Parking status updated!");
        });
    }

    private void showParkedStatus() {
        DateFormat time = DateFormat.getTimeInstance(DateFormat.SHORT);

        parkedStatus.setText(
                "Parked at " + time.format(new Date(parkedAt))
                        + ". Expires at "
                        + time.format(new Date(expiresAt)) + "."
        );
    }

    private void scheduleParkingExpiry() {
        cancelParkingExpiry();

        final String userId = getCurrentUserId();
        final long scheduledExpiry = expiresAt;

        if (userId == null || expiresAt <= 0) {
            return;
        }

        long remainingTime =
                scheduledExpiry - System.currentTimeMillis();

        if (remainingTime <= 0) {
            clearExpiredParkingStatus(userId, scheduledExpiry);
            return;
        }

        parkingExpiryRunnable = () -> {
            if (scheduledExpiry <= System.currentTimeMillis()) {
                clearExpiredParkingStatus(userId, scheduledExpiry);
            }
        };

        locationHandler.postDelayed(
                parkingExpiryRunnable,
                remainingTime
        );
    }

    private void clearExpiredParkingStatus(
            String userId,
            long scheduledExpiry
    ) {
        long storedExpiry = preferences.getLong(
                getParkingStatusKey(userId, "expires_at"),
                0
        );

        if (storedExpiry != scheduledExpiry
                || storedExpiry <= 0
                || System.currentTimeMillis() < storedExpiry) {
            return;
        }

        removeSavedParkingStatus(userId);

        if (userId.equals(getCurrentUserId())) {
            currentParkedSpot = null;
            parkedAt = 0;
            expiresAt = 0;

            if (parkedStatus != null) {
                parkedStatus.setText(
                        "You are not currently marked as parked."
                );
            }
        }
    }

    private void clearParkingStatus() {
        finishLocationRequest();
        cancelParkingExpiry();

        String userId = getCurrentUserId();

        if (currentParkedSpot != null) {
            currentParkedSpot.clear();
            currentParkedSpot = null;
        }

        if (userId != null && !userId.trim().isEmpty()) {
            removeSavedParkingStatus(userId);
        }

        parkedAt = 0;
        expiresAt = 0;

        parkedStatus.setText(
                "You are not currently marked as parked."
        );

        showToast("Parking status cleared.");
    }

    private void removeSavedParkingStatus(String userId) {
        preferences.edit()
                .remove(getParkingStatusKey(userId, "parked_at"))
                .remove(getParkingStatusKey(userId, "expires_at"))
                .remove(getParkingStatusKey(userId, "latitude"))
                .remove(getParkingStatusKey(userId, "longitude"))
                .apply();
    }

    private void cancelParkingExpiry() {
        if (parkingExpiryRunnable != null) {
            locationHandler.removeCallbacks(parkingExpiryRunnable);
            parkingExpiryRunnable = null;
        }
    }

    // ==================================================
    // FR5.1 - SAVED PARKING AREAS
    // ==================================================

    private void showAddParkingAreaDialog() {
        if (!isSignedIn()) {
            showToast("Please sign in first.");
            return;
        }

        if (parkingAreas.size() >= MAX_SAVED_AREAS) {
            showToast("You can save up to 3 parking areas.");
            return;
        }

        EditText input = new EditText(this);
        input.setHint("Enter parking area name");

        new AlertDialog.Builder(this)
                .setTitle("Add Parking Area")
                .setMessage(
                        "Your current GPS location will be saved "
                                + "as this parking area's location."
                )
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {

                    String name = input.getText().toString().trim();

                    if (name.isEmpty()) {
                        showToast("Please enter a name.");
                        return;
                    }

                    if (parkingAreas.size() >= MAX_SAVED_AREAS) {
                        showToast("You can save up to 3 parking areas.");
                        return;
                    }

                    if (!hasLocationPermission()) {
                        requestLocationPermissionIfNeeded();
                        showToast(
                                "Grant location permission, then try again."
                        );
                        return;
                    }

                    if (locationRequestPending) {
                        showToast(
                                "A location request is already in progress."
                        );
                        return;
                    }

                    requestFreshLocation(location -> {

                        String userId = getCurrentUserId();

                        if (userId == null || !userId.equals(activeUserId)) {
                            showToast("Please sign in again.");
                            return;
                        }

                        if (parkingAreas.size() >= MAX_SAVED_AREAS) {
                            showToast("You can save up to 3 parking areas.");
                            return;
                        }

                        ParkingArea area = new ParkingArea(
                                String.valueOf(System.currentTimeMillis()),
                                name,
                                location.getLatitude(),
                                location.getLongitude()
                        );

                        parkingAreas.add(area);

                        saveParkingAreas();
                        displayParkingAreas();

                        showToast(name + " added!");
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void displayParkingAreas() {
        parkingAreaList.removeAllViews();

        emptyParkingMessage.setVisibility(
                parkingAreas.isEmpty()
                        ? TextView.VISIBLE
                        : TextView.GONE
        );

        for (ParkingArea area : parkingAreas) {
            TextView areaView = new TextView(this);

            areaView.setText(
                    area.getName() + "     ✎\n"
                            + area.getLatitude() + ", "
                            + area.getLongitude()
            );

            areaView.setTextSize(14);
            areaView.setPadding(16, 20, 16, 20);

            areaView.setOnClickListener(view -> {
                String[] options = {"Edit name", "Delete"};

                new AlertDialog.Builder(this)
                        .setTitle(area.getName())
                        .setItems(options, (dialog, which) -> {

                            if (which == 0) {
                                showEditParkingAreaDialog(area);
                            } else if (which == 1) {
                                confirmDeleteParkingArea(area);
                            }
                        })
                        .show();
            });

            parkingAreaList.addView(areaView);
        }
    }

    private void showEditParkingAreaDialog(ParkingArea area) {
        EditText input = new EditText(this);
        input.setText(area.getName());
        input.setSelection(input.getText().length());

        new AlertDialog.Builder(this)
                .setTitle("Edit Parking Area")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {

                    String newName = input.getText().toString().trim();

                    if (newName.isEmpty()) {
                        showToast("Name cannot be empty.");
                        return;
                    }

                    area.setName(newName);

                    saveParkingAreas();
                    displayParkingAreas();

                    showToast("Parking area updated.");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDeleteParkingArea(ParkingArea area) {
        new AlertDialog.Builder(this)
                .setTitle("Delete Parking Area")
                .setMessage("Delete " + area.getName() + "?")
                .setPositiveButton("Delete", (dialog, which) -> {

                    parkingAreas.remove(area);

                    saveParkingAreas();
                    displayParkingAreas();

                    showToast("Parking area deleted.");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveParkingAreas() {
        String storageKey = getSavedAreasKey();

        if (storageKey == null) {
            return;
        }

        JSONArray jsonArray = new JSONArray();

        for (ParkingArea area : parkingAreas) {
            JSONObject object = new JSONObject();

            try {
                object.put("id", area.getId());
                object.put("name", area.getName());
                object.put("latitude", area.getLatitude());
                object.put("longitude", area.getLongitude());

                jsonArray.put(object);

            } catch (org.json.JSONException e) {
                e.printStackTrace();
            }
        }

        preferences.edit()
                .putString(storageKey, jsonArray.toString())
                .apply();
    }

    private void loadParkingAreas() {
        parkingAreas.clear();

        String storageKey = getSavedAreasKey();

        if (storageKey == null) {
            return;
        }

        String savedData = preferences.getString(storageKey, "[]");

        try {
            JSONArray jsonArray = new JSONArray(savedData);

            for (int i = 0;
                 i < jsonArray.length() && i < MAX_SAVED_AREAS;
                 i++) {

                JSONObject object = jsonArray.getJSONObject(i);

                String id = object.getString("id");
                String name = object.getString("name");

                double latitude = object.getDouble("latitude");
                double longitude = object.getDouble("longitude");

                if (!isValidCoordinates(latitude, longitude)) {
                    continue;
                }

                ParkingArea area = new ParkingArea(
                        id,
                        name,
                        latitude,
                        longitude
                );

                parkingAreas.add(area);
            }

        } catch (org.json.JSONException e) {
            e.printStackTrace();
        }
    }

    // ==================================================
    // SHARED GPS LOCATION REQUEST
    // ==================================================

    private void requestFreshLocation(LocationCallback callback) {

        if (!hasLocationPermission()) {
            requestLocationPermissionIfNeeded();
            showToast("Location permission is required.");
            return;
        }

        if (locationRequestPending) {
            showToast("A location request is already in progress.");
            return;
        }

        try {
            locationManager = (LocationManager)
                    getSystemService(Context.LOCATION_SERVICE);

            if (locationManager == null) {
                showToast("Location service is unavailable.");
                return;
            }

            String provider = null;

            if (checkSelfPermission(
                    Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
                    && locationManager.isProviderEnabled(
                    LocationManager.GPS_PROVIDER)) {

                provider = LocationManager.GPS_PROVIDER;

            } else if (locationManager.isProviderEnabled(
                    LocationManager.NETWORK_PROVIDER)) {

                provider = LocationManager.NETWORK_PROVIDER;
            }

            if (provider == null) {
                showToast("Please enable location services.");
                return;
            }

            locationRequestPending = true;

            pendingLocationListener = new LocationListener() {

                @Override
                public void onLocationChanged(Location location) {
                    if (location == null) {
                        return;
                    }

                    finishLocationRequest();

                    if (!isValidCoordinates(
                            location.getLatitude(),
                            location.getLongitude())) {
                        showToast("Received an invalid location.");
                        return;
                    }

                    callback.onLocationReceived(location);
                }

                @Override
                public void onProviderEnabled(String provider) {
                }

                @Override
                public void onProviderDisabled(String provider) {
                }

                @Override
                public void onStatusChanged(
                        String provider,
                        int status,
                        Bundle extras
                ) {
                }
            };

            locationManager.requestSingleUpdate(
                    provider,
                    pendingLocationListener,
                    Looper.getMainLooper()
            );

            locationTimeoutRunnable = () -> {
                if (locationRequestPending) {
                    finishLocationRequest();
                    showToast(
                            "Location request timed out. Please try again."
                    );
                }
            };

            locationHandler.postDelayed(
                    locationTimeoutRunnable,
                    LOCATION_TIMEOUT_MS
            );

            showToast("Getting your location...");

        } catch (SecurityException e) {
            finishLocationRequest();
            showToast("Location permission was not granted.");

        } catch (IllegalArgumentException e) {
            finishLocationRequest();
            showToast("Location provider is unavailable.");
        }
    }

    private void finishLocationRequest() {
        if (locationTimeoutRunnable != null) {
            locationHandler.removeCallbacks(locationTimeoutRunnable);
            locationTimeoutRunnable = null;
        }

        if (locationManager != null && pendingLocationListener != null) {
            try {
                locationManager.removeUpdates(pendingLocationListener);
            } catch (SecurityException ignored) {
            }
        }

        pendingLocationListener = null;
        locationRequestPending = false;
    }

    private boolean isValidCoordinates(
            double latitude,
            double longitude
    ) {
        return Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90
                && latitude <= 90
                && longitude >= -180
                && longitude <= 180;
    }

    private void showToast(String message) {
        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            if (hasLocationPermission()) {
                showToast("Location permission granted. You can try again.");
            } else {
                showToast(
                        "Location permission denied. GPS parking features are unavailable."
                );
            }
        }
    }

    @Override
    protected void onDestroy() {
        finishLocationRequest();
        cancelParkingExpiry();

        super.onDestroy();
    }
}
