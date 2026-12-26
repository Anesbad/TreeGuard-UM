package com.example.treeguardum.map;

public final class ZoneReportSummary {
    public final String reportId;
    public final boolean photoAvailable;
    public final String capturedAtIso;

    public ZoneReportSummary(String reportId, boolean photoAvailable, String capturedAtIso) {
        this.reportId = reportId;
        this.photoAvailable = photoAvailable;
        this.capturedAtIso = capturedAtIso;
    }
}
