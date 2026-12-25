package com.example.treeguardum.map;

import androidx.annotation.Nullable;

import java.util.List;

public final class MapFeedState {
    public final List<ZoneRecord> activeZones;
    public final boolean staleCache;
    @Nullable public final String fetchedAtIso;
    @Nullable public final String errorMessage;

    public MapFeedState(
            List<ZoneRecord> activeZones,
            boolean staleCache,
            @Nullable String fetchedAtIso,
            @Nullable String errorMessage
    ) {
        this.activeZones = activeZones;
        this.staleCache = staleCache;
        this.fetchedAtIso = fetchedAtIso;
        this.errorMessage = errorMessage;
    }
}
