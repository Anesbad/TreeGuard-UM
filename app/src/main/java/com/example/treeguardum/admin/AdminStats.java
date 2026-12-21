package com.example.treeguardum.admin;

import com.example.treeguardum.core.BinaryResponse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Each server bucket is a disjoint category/area/visibility combination. */
final class AdminStats {
    enum Dimension { CATEGORY, AREA, STATUS }

    static List<Map.Entry<String, Integer>> breakdown(AdminModels.AdminStatsResponse stats,
                                                       Dimension dimension) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (AdminModels.AdminStatsBucket bucket : stats.safeBuckets()) {
            String label;
            switch (dimension) {
                case CATEGORY: label = AdminLabels.category(bucket.category); break;
                case STATUS: label = AdminLabels.visibility(bucket.status); break;
                default: label = bucket.area == null ? "Unassigned area" : bucket.area;
            }
            counts.merge(label, bucket.count, Integer::sum);
        }
        List<Map.Entry<String, Integer>> rows = new ArrayList<>(counts.entrySet());
        rows.sort(Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()));
        return rows;
    }

    static byte[] csvBytes(BinaryResponse response) throws IOException {
        String mime = response.getContentType();
        if (mime == null || !"text/csv".equalsIgnoreCase(mime.split(";", 2)[0].trim())
                || response.getBytes().length == 0) {
            throw new IOException("Expected a non-empty CSV response");
        }
        return response.getBytes();
    }
}
