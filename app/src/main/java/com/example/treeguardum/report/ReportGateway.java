package com.example.treeguardum.report;

import com.example.treeguardum.core.*;
import java.io.File;
import java.util.*;
import okhttp3.*;

final class ReportGateway {
    private final ApiClient client = AppContainer.getInstance().getApiClient();

    ReportData.Receipt publish(ReportStore.Entry row, File file) throws ApiError {
        RequestBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("report", row.payload)
                .addFormDataPart("photo", "report.jpg", RequestBody.create(file, MediaType.get("image/jpeg")))
                .build();
        ReportData.Receipt result = client.postForOwner("/reports",body,row.id,row.owner,ReportData.Receipt.class);
        if (!row.id.equals(result.report_id) || result.zone_state == null)
            throw new ApiError(502,"INVALID_ACK","Missing upload acknowledgement.",null,0,null);
        return result;
    }

    List<ReportData.Receipt> mine() throws ApiError {
        List<ReportData.Receipt> rows = new ArrayList<>();
        Map<String,String> q = new HashMap<>();
        q.put("limit","50");
        Set<String> seen = new HashSet<>();
        do {
            ReportData.Page p = client.getJson("/reports/mine",q,ReportData.Page.class);
            if (p.reports == null) throw new ApiError(502,"INVALID_PAGE","Unexpected history format.",null,0,null);
            rows.addAll(p.reports);
            if (p.next_cursor == null || p.next_cursor.isEmpty() || !seen.add(p.next_cursor)) break;
            q.put("cursor",p.next_cursor);
        } while (rows.size() < 500);
        return rows;
    }
}
