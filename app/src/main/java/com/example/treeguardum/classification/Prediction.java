package com.example.treeguardum.classification;

import com.example.treeguardum.report.ReportData;
import java.io.*;
import java.util.Arrays;

public final class Prediction {
    public static final String VERSION = "clip-b32-int8-prompts-v1";
    public final String category, reason;
    public final Double score;

    private Prediction(String category, Double score, String reason) {
        this.category = category;
        this.score = score;
        this.reason = reason;
    }

    public static Prediction manual(String reason) {
        return new Prediction(null, null, reason);
    }

    public void applyTo(ReportData report) {
        report.ai_category = category;
        report.ai_score = score;
        report.model_version = category == null ? null : VERSION;
        report.fallback_reason = reason;
    }

    // Each class can have several visual descriptions. Keep its closest match.
    static Prediction classify(float[] image, BufferedReader prompts) throws IOException {
        double norm = 0;
        for (float x : image) norm += x * (double)x;
        if (image.length != 512 || !Double.isFinite(norm) || norm <= 0)
            throw new IOException("Invalid image embedding");
        norm = Math.sqrt(norm);
        double[] matches = new double[ReportData.TYPES.length];
        Arrays.fill(matches, Double.NEGATIVE_INFINITY);
        String line;
        while ((line = prompts.readLine()) != null) {
            String[] fields = line.split("\\t");
            int index = Arrays.asList(ReportData.TYPES).indexOf(fields[0]);
            if (index < 0 || fields.length != image.length + 1)
                throw new IOException("Invalid prompt");
            double dot = 0;
            for (int i = 0; i < image.length; i++)
                dot += image[i] * Double.parseDouble(fields[i + 1]);
            matches[index] = Math.max(matches[index], dot / norm);
        }
        return rank(matches);
    }

    static Prediction rank(double[] matches) {
        int best = 0;
        for (int i = 0; i < matches.length; i++) {
            if (!Double.isFinite(matches[i])) return manual("model_unavailable");
            if (matches[i] > matches[best]) best = i;
        }
        double total = 0;
        for (double match : matches) total += Math.exp(100 * (match - matches[best]));
        double score = 1 / total;
        return new Prediction(ReportData.TYPES[best], score, score < 0.70 ? "low_confidence" : null);
    }
}
