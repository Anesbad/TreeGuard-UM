package com.example.treeguardum.classification;

import android.content.Context;
import java.io.File;

/** The pilot has not met the team's suggestion coverage and device gates. */
public final class PhotoClassifier {
    private PhotoClassifier() {}
    public static Prediction classify(Context context, File photo) {
        return Prediction.manual("validation_pending");
    }
}
