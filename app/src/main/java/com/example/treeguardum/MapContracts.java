package com.example.treeguardum.map;

import android.widget.ImageView;

public final class MapContracts {
    private MapContracts() {}

    public interface AuthTokenProvider {
        void getFreshIdToken(TokenCallback callback);

        interface TokenCallback {
            void onSuccess(String bearerToken);
            void onError(String message);
        }
    }

    public interface PhotoLoader {
        void loadSignedPhoto(ImageView target, String signedUrl, Runnable onError);
    }

    public interface ApiCallback<T> {
        void onSuccess(T result);
        void onError(int httpCode, String code, String message);
    }
}
