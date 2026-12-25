package com.example.treeguardum.report;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;

final class PhotoCodec {
    static File clean(Context c, Uri uri) throws IOException {
        int rotation;
        boolean flip;
        try (InputStream in = open(c,uri)) {
            ExifInterface exif = new ExifInterface(in);
            rotation = exif.getRotationDegrees();
            flip = exif.isFlipped();
        } catch (IOException e) { rotation=0; flip=false; }
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inJustDecodeBounds = true;
        try (InputStream in = open(c,uri)) { BitmapFactory.decodeStream(in,null,opt); }
        if (opt.outWidth<=0 || opt.outHeight<=0) throw new IOException("Invalid image");
        opt.inSampleSize=1;
        while (Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize > 2048) opt.inSampleSize*=2;
        opt.inJustDecodeBounds=false;
        Bitmap src;
        try (InputStream in=open(c,uri)) { src=BitmapFactory.decodeStream(in,null,opt); }
        if (src==null) throw new IOException("Cannot decode image");
        Matrix m=new Matrix();
        float ratio=Math.min(1f,1280f/Math.max(src.getWidth(),src.getHeight()));
        m.setScale(flip ? -ratio : ratio,ratio);
        m.postRotate(rotation);
        Bitmap out=Bitmap.createBitmap(src,0,0,src.getWidth(),src.getHeight(),m,true);
        if (src!=out) src.recycle();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for (int q=90;q>=30;q-=10) {
            bytes.reset();
            if (!out.compress(Bitmap.CompressFormat.JPEG,q,bytes)) throw new IOException("JPEG failed");
            if (bytes.size()<=524288) break;
        }
        out.recycle();
        if (bytes.size()>524288) throw new IOException("Photo too large");
        File result=File.createTempFile("m2-preview-",".jpg",c.getCacheDir());
        try (FileOutputStream f=new FileOutputStream(result)) { bytes.writeTo(f); }
        return result;
    }

    private static InputStream open(Context c, Uri uri) throws IOException {
        InputStream in=c.getContentResolver().openInputStream(uri);
        if (in==null) throw new FileNotFoundException();
        return in;
    }
}
