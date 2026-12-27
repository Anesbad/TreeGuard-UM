package com.example.treeguardum.map;

import com.example.treeguardum.core.*;
import com.google.gson.*;
import java.util.*;

final class MapApiClient {
    private final ApiClient api=AppContainer.getInstance().getApiClient();

    List<ZoneRecord> zones() throws ApiError {
        List<ZoneRecord> result=new ArrayList<>();
        for(JsonObject page:pages("/zones")){
            for(JsonElement row:page.getAsJsonArray("zones")){
                ZoneRecord zone=parseSingleZoneObject(row.getAsJsonObject());
                if(zone.state.isActiveOnMap())result.add(zone);
            }
        }
        return result;
    }

    ZoneRecord detail(String id) throws ApiError {
        List<JsonObject> all=pages("/zones/"+id);
        JsonObject first=all.get(0);
        for(int i=1;i<all.size();i++)first.getAsJsonArray("reports").addAll(all.get(i).getAsJsonArray("reports"));
        return parseSingleZoneObject(first);
    }

    private List<JsonObject> pages(String path) throws ApiError {
        List<JsonObject> pages=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        String cursor=null;
        do {
            JsonObject page=api.getJson(path,Collections.singletonMap("cursor",cursor),JsonObject.class);
            pages.add(page);
            cursor=optString(page,"next_cursor",null);
        } while(cursor!=null&&seen.add(cursor));
        return pages;
    }

    private static ZoneRecord parseSingleZoneObject(JsonObject obj) {
        String id = obj.get("id").getAsString();
        ZoneCategory category = ZoneCategory.fromApi(optString(obj, "category", "other"));
        ZoneState state = ZoneState.fromApi(optString(obj, "state", "community_reported"));
        double lat = obj.has("lat") ? obj.get("lat").getAsDouble() : 0.0;
        double lng = obj.has("lng") ? obj.get("lng").getAsDouble() : 0.0;
        int radius = obj.has("radius_m") ? obj.get("radius_m").getAsInt() : 35;
        int count = obj.has("visible_count") ? obj.get("visible_count").getAsInt() : 1;
        String updated = optString(obj, "updated_at", "");

        List<ZoneReportSummary> reports = new ArrayList<>();
        if (obj.has("reports") && obj.get("reports").isJsonArray()) {
            for (JsonElement rEl : obj.getAsJsonArray("reports")) {
                JsonObject rObj = rEl.getAsJsonObject();
                reports.add(new ZoneReportSummary(
                        optString(rObj, "report_id", ""),
                        rObj.has("photo_available") && rObj.get("photo_available").getAsBoolean(),
                        optString(rObj, "captured_at", "")
                ));
            }
        }
        return new ZoneRecord(id, category, state, lat, lng, radius, count, updated, reports);
    }

    private static String optString(JsonObject obj, String key, String fallback) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback;
    }
}
