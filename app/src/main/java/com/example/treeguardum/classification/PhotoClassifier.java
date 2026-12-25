package com.example.treeguardum.classification;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public final class PhotoClassifier {
    private static final int SIZE = 224;
    private static final float[] MEAN = {0.48145466f, 0.4578275f, 0.40821073f};
    private static final float[] STD = {0.26862954f, 0.26130258f, 0.27577711f};

    private PhotoClassifier() {}

    // Serialize sessions to limit peak native memory when the photo changes quickly.
    public static synchronized Prediction classify(Context context, File photo) {
        try {
            float[] pixels = preprocess(photo);
            if (pixels == null) return Prediction.manual("invalid_input");
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(2);
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT);
                try (OrtSession session = env.createSession(model(context).getPath(), options);
                     OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(pixels),
                             new long[]{1, 3, SIZE, SIZE});
                     OrtSession.Result result = session.run(Collections.singletonMap("pixel_values", input));
                     BufferedReader prompts = new BufferedReader(new InputStreamReader(
                             context.getAssets().open("m3/prompts.tsv"), StandardCharsets.US_ASCII))) {
                    float[][] embedding = (float[][]) result.get(0).getValue();
                    return Prediction.classify(embedding[0], prompts);
                }
            }
        } catch (IOException | LinkageError e) {
            return Prediction.manual("model_unavailable");
        } catch (OrtException | RuntimeException e) {
            return Prediction.manual("inference_error");
        }
    }

    // Stream the asset to private cache to avoid an 89 MB Java heap allocation.
    private static File model(Context context) throws IOException {
        File dir = context.getCodeCacheDir();
        File model = new File(dir, Prediction.VERSION + ".onnx");
        if (model.isFile()) return model;
        File tmp = File.createTempFile("m3-", ".tmp", dir);
        try {
            try (InputStream in = context.getAssets().open("m3/vision_model_quantized.onnx");
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(model)) throw new IOException("Cannot cache model");
            return model;
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    private static float[] preprocess(File photo) {
        Bitmap source = BitmapFactory.decodeFile(photo.getPath());
        if (source == null) return null;
        int side = Math.min(source.getWidth(), source.getHeight());
        Bitmap crop = Bitmap.createBitmap(source, (source.getWidth() - side) / 2,
                (source.getHeight() - side) / 2, side, side);
        Bitmap scaled = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true);
        int[] rgb = new int[SIZE * SIZE];
        scaled.getPixels(rgb, 0, SIZE, 0, 0, SIZE, SIZE);
        scaled.recycle();
        if (crop != scaled) crop.recycle();
        if (source != crop) source.recycle();
        float[] values = new float[3 * rgb.length];
        for (int c = 0; c < 3; c++) {
            for (int i = 0; i < rgb.length; i++) {
                int channel = (rgb[i] >> (16 - 8 * c)) & 255;
                values[c * rgb.length + i] = (channel / 255f - MEAN[c]) / STD[c];
            }
        }
        return values;
    }
}
