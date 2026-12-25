package com.example.treeguardum.map;

public final class SignedPhotoResponse {
    public final String signedUrl;
    public final String expiresAtIso;

    public SignedPhotoResponse(String signedUrl, String expiresAtIso) {
        this.signedUrl = signedUrl;
        this.expiresAtIso = expiresAtIso;
    }
}
