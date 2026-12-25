package com.example.treeguardum.classification;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.treeguardum.report.ReportData;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoClassifierTest {
    @Test public void packagedModelRunsOffline() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File photo = File.createTempFile("m3-test-", ".jpg", context.getCacheDir());
        try {
            assertEquals("invalid_input", PhotoClassifier.classify(context, photo).reason);
            // Synthetic input verifies the Android runtime and assets, not accuracy.
            Bitmap bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(0xff517352);
            try (FileOutputStream out = new FileOutputStream(photo)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out));
            }
            Prediction result = PhotoClassifier.classify(context, photo);
            assertTrue(result.reason, Arrays.asList(ReportData.TYPES).contains(result.category));
            assertTrue(result.score >= 0 && result.score <= 1);
        } finally {
            photo.delete();
        }
    }
}
