package com.example.treeguardum.core;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Binary HTTP response wrapper (used for CSV downloads and media reads).
 */
public final class BinaryResponse {
    private final byte[] bytes;
    private final String contentType;
    private final String contentDisposition;

    public BinaryResponse(
            @NonNull byte[] bytes,
            @Nullable String contentType,
            @Nullable String contentDisposition
    ) {
        this.bytes = bytes;
        this.contentType = contentType;
        this.contentDisposition = contentDisposition;
    }

    @NonNull
    public byte[] getBytes() {
        return bytes;
    }

    @Nullable
    public String getContentType() {
        return contentType;
    }

    @Nullable
    public String getContentDisposition() {
        return contentDisposition;
    }
}
