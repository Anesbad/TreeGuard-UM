package com.example.treeguardum.classification;

import com.example.treeguardum.report.ReportData;
import org.junit.Test;
import static org.junit.Assert.*;

public class PredictionTest {
    @Test public void everyCategoryCanWin() {
        for (int i=0; i<5; i++) {
            double[] values = new double[5];
            values[i] = .1;
            Prediction p = Prediction.rank(values);
            assertEquals(ReportData.TYPES[i], p.category);
            assertNull(p.reason);
            assertTrue(p.score > .99 && p.score <= 1);
        }
    }

    @Test public void ambiguousScoresKeepMetadataButRequireManualChoice() {
        Prediction p = Prediction.rank(new double[]{.1,.2,.3,.3,.1});
        assertEquals("low_confidence", p.reason);
        assertEquals(.5, p.score, .001);
    }

    @Test public void restoredPredictionPreservesOverrideInQueue() {
        Prediction p = Prediction.rank(new double[]{0,0,.3,0,0});
        ReportData report = new ReportData();
        report.category = "blocked_road";
        ReportData.JSON.fromJson(ReportData.JSON.toJson(p), Prediction.class).applyTo(report);
        ReportData saved = ReportData.JSON.fromJson(ReportData.JSON.toJson(report), ReportData.class);
        assertEquals("blocked_road", saved.category);
        assertEquals("fallen_tree", saved.ai_category);
        assertEquals(p.score, saved.ai_score);
        assertEquals(Prediction.VERSION, saved.model_version);
        assertNull(saved.fallback_reason);
    }

    @Test public void invalidScoresFallBack() {
        ReportData report = new ReportData();
        Prediction.rank(new double[]{0,0,Double.NaN,0,0}).applyTo(report);
        assertNull(report.ai_score);
        assertNull(report.ai_category);
        assertNull(report.model_version);
        assertEquals("model_unavailable", report.fallback_reason);
    }
}
