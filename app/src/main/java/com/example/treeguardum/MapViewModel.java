package com.example.treeguardum.map;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import org.maplibre.android.geometry.LatLngBounds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MapViewModel extends ViewModel {
    private final MutableLiveData<MapFeedState> feedState = new MutableLiveData<>();
    private final MutableLiveData<ZoneRecord> selectedZoneDetail = new MutableLiveData<>();
    private final MutableLiveData<String> toastEvent = new MutableLiveData<>();

    private List<ZoneRecord> cachedZones = Collections.emptyList();
    @Nullable private String cachedAtIso = null;

    public LiveData<MapFeedState> getFeedState() { return feedState; }
    public LiveData<ZoneRecord> getSelectedZoneDetail() { return selectedZoneDetail; }
    public LiveData<String> getToastEvent() { return toastEvent; }

    public void refreshZones(MapApiClient client, @Nullable LatLngBounds bounds) {
        client.fetchZones(bounds, new MapContracts.ApiCallback<List<ZoneRecord>>() {
            @Override
            public void onSuccess(List<ZoneRecord> activeZones) {
                cachedZones = activeZones;
                cachedAtIso = String.valueOf(System.currentTimeMillis());
                feedState.postValue(new MapFeedState(activeZones, false, cachedAtIso, null));
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                feedState.postValue(new MapFeedState(cachedZones, true, cachedAtIso, message));
            }
        });
    }

    public void loadZoneDetail(MapApiClient client, ZoneRecord fallbackZone) {
        selectedZoneDetail.postValue(fallbackZone);
        client.fetchZoneDetail(fallbackZone.id, new MapContracts.ApiCallback<ZoneRecord>() {
            @Override
            public void onSuccess(ZoneRecord detail) {
                if (!detail.state.isActiveOnMap()) {
                    removeZoneLocally(detail.id);
                    toastEvent.postValue("This hazard zone is now closed.");
                    return;
                }
                selectedZoneDetail.postValue(detail);
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                if (httpCode == 404) {
                    removeZoneLocally(fallbackZone.id);
                    toastEvent.postValue("Zone is no longer active.");
                }
            }
        });
    }

    public void removeZoneLocally(String zoneId) {
        List<ZoneRecord> next = new ArrayList<>();
        for (ZoneRecord z : cachedZones) {
            if (!z.id.equals(zoneId)) next.add(z);
        }
        cachedZones = next;
        feedState.postValue(new MapFeedState(cachedZones, true, cachedAtIso, null));
    }

    public void submitFlag(MapApiClient client, String zoneId, String reportId, FlagReason reason) {
        client.flagReport(reportId, reason, new MapContracts.ApiCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                toastEvent.postValue("Photo flagged for admin review.");
                loadZoneDetail(client, findCachedOrStub(zoneId));
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                toastEvent.postValue(message);
            }
        });
    }

    private ZoneRecord findCachedOrStub(String zoneId) {
        for (ZoneRecord z : cachedZones) {
            if (z.id.equals(zoneId)) return z;
        }
        return new ZoneRecord(zoneId, ZoneCategory.OTHER, ZoneState.COMMUNITY_REPORTED,
                3.1209, 101.6538, 35, 1, "", Collections.emptyList());
    }
}
