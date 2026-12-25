package com.example.treeguardum.map;

import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.CircleLayer;
import org.maplibre.android.style.layers.FillLayer;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.layers.SymbolLayer;
import org.maplibre.android.style.sources.GeoJsonSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CampusMapFragment extends Fragment {
    private static final String SOURCE_CAMPUS_BOUNDARY = "um-campus-boundary-src";
    private static final String SOURCE_ZONES = "treeguard-zones-src";
    private static final String LAYER_CAMPUS_FILL = "um-campus-fill";
    private static final String LAYER_CAMPUS_LINE = "um-campus-line";
    private static final String LAYER_ZONE_CIRCLE = "treeguard-zone-circle";
    private static final String LAYER_ZONE_SYMBOL = "treeguard-zone-symbol";

    private static final LatLng UM_CENTER = new LatLng(3.1209, 101.6538);

    private MapView mapView;
    @Nullable private MapLibreMap mapLibreMap;
    private TextView tvStatusBanner;
    private MapViewModel viewModel;
    private MapApiClient apiClient;
    private MapContracts.PhotoLoader photoLoader;

    public void configureDependencies(MapApiClient apiClient, MapContracts.PhotoLoader photoLoader) {
        this.apiClient = apiClient;
        this.photoLoader = photoLoader;
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        return inflater.inflate(android.R.layout.activity_list_item, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(MapViewModel.class);

        mapView = view.findViewById(com.example.treeguardum.R.id.mapView);
        tvStatusBanner = view.findViewById(android.R.id.text1);

        if (mapView != null) {
            mapView.onCreate(savedInstanceState);
            mapView.getMapAsync(map -> {
                this.mapLibreMap = map;
                map.setStyle(new Style.Builder().fromUri("asset://um_campus_style.json"), style -> {
                    initCampusBoundaryLayer(style);
                    initZonesLayers(style);
                    bindMapClickHandler(map);
                    observeViewModel();
                    triggerRefresh();
                });
            });
        }
    }

    private void initCampusBoundaryLayer(Style style) {
        String campusGeoJson = loadAssetString("asset://um_campus_boundary.geojson");
        if (!TextUtils.isEmpty(campusGeoJson)) {
            style.addSource(new GeoJsonSource(SOURCE_CAMPUS_BOUNDARY, campusGeoJson));
            style.addLayer(new FillLayer(LAYER_CAMPUS_FILL, SOURCE_CAMPUS_BOUNDARY)
                    .withProperties(PropertyFactory.fillColor(Color.argb(24, 31, 78, 121))));
            style.addLayer(new LineLayer(LAYER_CAMPUS_LINE, SOURCE_CAMPUS_BOUNDARY)
                    .withProperties(
                            PropertyFactory.lineColor(Color.rgb(31, 78, 121)),
                            PropertyFactory.lineWidth(2f)
                    ));
        }
        if (mapLibreMap != null) {
            mapLibreMap.setCameraPosition(new CameraPosition.Builder()
                    .target(UM_CENTER)
                    .zoom(15.2f)
                    .build());
        }
    }

    private void initZonesLayers(Style style) {
        style.addSource(new GeoJsonSource(SOURCE_ZONES, "{\"type\":\"FeatureCollection\",\"features\":[]}"));

        style.addLayer(new CircleLayer(LAYER_ZONE_CIRCLE, SOURCE_ZONES)
                .withProperties(
                        PropertyFactory.circleRadius(Expression.match(
                                Expression.get("state"),
                                Expression.literal(24f),
                                Expression.stop("corroborated", 34f),
                                Expression.stop("community_reported", 24f)
                        )),
                        PropertyFactory.circleColor(Expression.match(
                                Expression.get("state"),
                                Expression.literal(Color.argb(110, 217, 48, 37)),
                                Expression.stop("corroborated", Color.argb(150, 179, 20, 18)),
                                Expression.stop("community_reported", Color.argb(100, 234, 134, 0))
                        )),
                        PropertyFactory.circleStrokeWidth(2.5f),
                        PropertyFactory.circleStrokeColor(Color.WHITE)
                ));

        style.addLayer(new SymbolLayer(LAYER_ZONE_SYMBOL, SOURCE_ZONES)
                .withProperties(
                        PropertyFactory.textField(Expression.get("badge")),
                        PropertyFactory.textSize(12f),
                        PropertyFactory.textColor(Color.WHITE),
                        PropertyFactory.textHaloColor(Color.BLACK),
                        PropertyFactory.textHaloWidth(1.5f),
                        PropertyFactory.textAllowOverlap(false)
                ));
    }

    private void bindMapClickHandler(MapLibreMap map) {
        map.addOnMapClickListener(point -> {
            android.graphics.PointF screenPt = map.getProjection().toScreenLocation(point);
            List<org.maplibre.geojson.Feature> hits =
                    map.queryRenderedFeatures(screenPt, LAYER_ZONE_CIRCLE, LAYER_ZONE_SYMBOL);
            if (hits.isEmpty()) return false;

            org.maplibre.geojson.Feature hit = hits.get(0);
            String zoneId = hit.getStringProperty("id");
            if (TextUtils.isEmpty(zoneId)) return false;

            ZoneRecord stub = new ZoneRecord(
                    zoneId,
                    ZoneCategory.fromApi(hit.getStringProperty("category")),
                    ZoneState.fromApi(hit.getStringProperty("state")),
                    point.getLatitude(),
                    point.getLongitude(),
                    hit.hasNonNullValueForProperty("radius_m") ? hit.getNumberProperty("radius_m").intValue() : 35,
                    hit.hasNonNullValueForProperty("visible_count") ? hit.getNumberProperty("visible_count").intValue() : 1,
                    hit.getStringProperty("updated_at"),
                    Collections.emptyList()
            );
            showZoneBottomSheet(stub);
            return true;
        });
    }

    private void observeViewModel() {
        viewModel.getFeedState().observe(getViewLifecycleOwner(), state -> {
            if (state == null) return;
            renderZonesGeoJson(state.activeZones);

            if (state.staleCache) {
                String when = state.fetchedAtIso != null ? " (cached)" : "";
                tvStatusBanner.setVisibility(View.VISIBLE);
                tvStatusBanner.setText("Showing cached map data" + when +
                        (state.errorMessage != null ? " — " + state.errorMessage : ""));
            } else {
                tvStatusBanner.setVisibility(View.GONE);
            }
        });

        viewModel.getToastEvent().observe(getViewLifecycleOwner(), msg -> {
            if (!TextUtils.isEmpty(msg) && getContext() != null) {
                Toast.makeText(getContext(), msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void renderZonesGeoJson(List<ZoneRecord> zones) {
        if (mapLibreMap == null || mapLibreMap.getStyle() == null) return;
        GeoJsonSource source = mapLibreMap.getStyle().getSourceAs(SOURCE_ZONES);
        if (source == null) return;

        List<org.maplibre.geojson.Feature> features = new ArrayList<>();
        for (ZoneRecord z : zones) {
            if (!z.state.isActiveOnMap()) continue;
            org.maplibre.geojson.Point pt = org.maplibre.geojson.Point.fromLngLat(z.lng, z.lat);
            org.maplibre.geojson.Feature f = org.maplibre.geojson.Feature.fromGeometry(pt, null, z.id);
            f.addStringProperty("id", z.id);
            f.addStringProperty("category", z.category.apiValue);
            f.addStringProperty("state", z.state.apiValue);
            f.addNumberProperty("radius_m", z.radiusMeters);
            f.addNumberProperty("visible_count", z.visibleCount);
            f.addStringProperty("updated_at", z.updatedAtIso);
            f.addStringProperty("badge", z.badgeText());
            features.add(f);
        }
        source.setGeoJson(org.maplibre.geojson.FeatureCollection.fromFeatures(features));
    }

    private void showZoneBottomSheet(ZoneRecord initialZone) {
        if (getContext() == null || apiClient == null) return;

        BottomSheetDialog dialog = new BottomSheetDialog(getContext());
        View sheet = LayoutInflater.from(getContext()).inflate(android.R.layout.simple_list_item_2, null);
        dialog.setContentView(sheet);

        TextView tvTitle = sheet.findViewById(android.R.id.text1);
        TextView tvMeta = sheet.findViewById(android.R.id.text2);
        tvTitle.setText(initialZone.category.label + " · " + initialZone.badgeText());
        tvMeta.setText("Updated: " + initialZone.updatedAtIso + " · Tap to flag photo in full sheet.");

        viewModel.loadZoneDetail(apiClient, initialZone);
        viewModel.getSelectedZoneDetail().observe(getViewLifecycleOwner(), detail -> {
            if (detail == null || !detail.id.equals(initialZone.id)) return;
            tvTitle.setText(detail.category.label + " · " + detail.badgeText());
            tvMeta.setText("Updated: " + detail.updatedAtIso + " · Reports: " + detail.reports.size());

            if (!detail.reports.isEmpty() && photoLoader != null) {
                ZoneReportSummary first = detail.reports.get(0);
                if (first.photoAvailable) {
                    apiClient.fetchSignedPhotoUrl(first.reportId, new MapContracts.ApiCallback<SignedPhotoResponse>() {
                        @Override
                        public void onSuccess(SignedPhotoResponse resp) {
                            if (getActivity() != null) {
                                getActivity().runOnUiThread(() -> showFlagDialog(detail.id, first.reportId));
                            }
                        }

                        @Override
                        public void onError(int httpCode, String code, String message) {
                            // Suppressed or unavailable photo stays hidden.
                        }
                    });
                }
            }
        });

        dialog.show();
    }

    private void showFlagDialog(String zoneId, String reportId) {
        if (getContext() == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
        builder.setTitle("Flag Hazard Photo");

        RadioGroup group = new RadioGroup(getContext());
        for (FlagReason r : FlagReason.values()) {
            RadioButton rb = new RadioButton(getContext());
            rb.setText(r.label);
            rb.setTag(r);
            group.addView(rb);
        }
        group.check(group.getChildAt(0).getId());
        builder.setView(group);

        builder.setPositiveButton("Flag", (d, w) -> {
            int checkedId = group.getCheckedRadioButtonId();
            View checked = group.findViewById(checkedId);
            FlagReason reason = checked != null && checked.getTag() instanceof FlagReason
                    ? (FlagReason) checked.getTag() : FlagReason.UNRELATED;
            viewModel.submitFlag(apiClient, zoneId, reportId, reason);
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    public void triggerRefresh() {
        if (apiClient == null) return;
        LatLngBounds bounds = mapLibreMap != null
                ? mapLibreMap.getProjection().getVisibleRegion().latLngBounds
                : null;
        viewModel.refreshZones(apiClient, bounds);
    }

    public void focusZone(double lat, double lng) {
        if (mapLibreMap != null) {
            mapLibreMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lng), 16.5f));
        }
    }

    private String loadAssetString(String assetUri) {
        if (getContext() == null || !assetUri.startsWith("asset://")) return "";
        String path = assetUri.substring("asset://".length());
        try (InputStream is = getContext().getAssets().open(path)) {
            byte[] buf = new byte[is.available()];
            int read = is.read(buf);
            return read > 0 ? new String(buf, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    @Override public void onStart() { super.onStart(); if (mapView != null) mapView.onStart(); }
    @Override public void onResume() { super.onResume(); if (mapView != null) mapView.onResume(); }
    @Override public void onPause() { super.onPause(); if (mapView != null) mapView.onPause(); }
    @Override public void onStop() { super.onStop(); if (mapView != null) mapView.onStop(); }
    @Override public void onDestroyView() { super.onDestroyView(); if (mapView != null) mapView.onDestroy(); mapView = null; }
    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mapView != null) mapView.onSaveInstanceState(outState);
    }
}
