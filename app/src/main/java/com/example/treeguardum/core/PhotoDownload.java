package com.example.treeguardum.core;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import okhttp3.*;

public final class PhotoDownload {
    private static final int MAX_PHOTO_BYTES = 512 * 1024;
    private static final OkHttpClient photoHttpClient = ApiClient.defaultHttpClient();
    private PhotoDownload() {}

    public static Bitmap load( String signedUrl) throws IOException {
        okhttp3.HttpUrl url = okhttp3.HttpUrl.parse(signedUrl);
        if (url == null || !url.username().isEmpty() || !url.password().isEmpty()) return null;
        boolean localFixture = com.example.treeguardum.BuildConfig.DEBUG
                && "http://127.0.0.1:8786/v1".equals(ApiConfig.baseUrl())
                && "127.0.0.1".equals(url.host()) && url.port() == 8786
                && url.encodedPath().startsWith("/v1/fixture-photo/");
        okhttp3.HttpUrl api = okhttp3.HttpUrl.get(ApiConfig.baseUrl());
        if (!localFixture && (!url.isHttps() || !api.host().equals(url.host()) || api.port() != url.port())) {
            return null;
        }
        Request request = new Request.Builder()
                .url(url)
                .get()
                .header("Cache-Control", "no-store")
                .build();
        try (Response response = photoHttpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                return null;
            }
            ResponseBody body = response.body();
            if (body == null) {
                return null;
            }
            long length = body.contentLength();
            if (length > MAX_PHOTO_BYTES) {
                return null;
            }
            byte[] bytes = response.peekBody(MAX_PHOTO_BYTES + 1L).bytes();
            if (bytes.length == 0 || bytes.length > MAX_PHOTO_BYTES) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, 1280);
            opts.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        }
    }

    private static int computeSampleSize(int width, int height, int maxDim) {
        int sample = 1;
        int largest = Math.max(width, height);
        while (largest / sample > maxDim) {
            sample *= 2;
        }
        return sample;
    }

}
