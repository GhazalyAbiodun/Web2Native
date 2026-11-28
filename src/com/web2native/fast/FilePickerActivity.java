package com.web2native.fast;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.webkit.ValueCallback;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Transparent activity that owns a system media picker.
 *
 * WebView file choosers need an Activity to receive the result. The WebView may
 * be attached to the overlay window rather than MainActivity, so the chooser is
 * launched from this dedicated activity. Selected content:// URIs are copied
 * into this app's cache and handed to the WebView as local file URIs, which the
 * WebView can read reliably for upload.
 */
public class FilePickerActivity extends Activity {
    private static final String TAG = "Web2Native";
    private static final int REQUEST_PICK = 9001;

    private static ValueCallback<Uri[]> pending;

    /** Remember the WebView callback before launching the picker. */
    public static void pick(ValueCallback<Uri[]> callback) {
        pending = callback;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        /* Web2Native chat accepts images, video, audio and documents. A system
           picker with all openable media also covers files from other apps. */
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"image/*", "video/*", "audio/*", "application/pdf"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

        try {
            Log.d(TAG, "DIAG file chooser launched");
            startActivityForResult(Intent.createChooser(intent, "Select media"), REQUEST_PICK);
        } catch (Exception error) {
            Log.w(TAG, "file chooser unavailable", error);
            deliver(null);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK) {
            return;
        }
        List<Uri> selected = new ArrayList<>();
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                for (int i = 0; i < count; i++) {
                    selected.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                selected.add(data.getData());
            }
        }

        List<Uri> readable = new ArrayList<>();
        for (Uri uri : selected) {
            Uri local = copyToCache(uri);
            readable.add(local == null ? uri : local);
        }
        Uri[] results = readable.isEmpty() ? null : readable.toArray(new Uri[0]);
        Log.d(TAG, "DIAG file chooser result count="
                + (results == null ? 0 : results.length));
        deliver(results);
        finish();
    }

    /** Copy a content:// document into the app cache so WebView can read it. */
    private Uri copyToCache(Uri uri) {
        ContentResolver resolver = getContentResolver();
        String name = "upload";
        try {
            Cursor cursor = resolver.query(uri, null, null, null, null);
            if (cursor != null) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0 && cursor.moveToFirst()) {
                    String value = cursor.getString(column);
                    if (value != null && value.length() > 0) {
                        name = value;
                    }
                }
                cursor.close();
            }
        } catch (Exception error) {
            Log.w(TAG, "could not read display name", error);
        }

        /* Keep only a safe basename. */
        name = new File(name).getName().replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() == 0) {
            name = "upload";
        }

        File target = new File(getCacheDir(), "picker_" + System.currentTimeMillis() + "_" + name);
        InputStream input = null;
        FileOutputStream output = null;
        long size = 0;
        try {
            input = resolver.openInputStream(uri);
            if (input == null) {
                Log.w(TAG, "could not open selected file");
                return null;
            }
            output = new FileOutputStream(target);
            byte[] buffer = new byte[16384];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                size += read;
            }
            output.flush();
            Log.d(TAG, "DIAG copied selected file name=" + name + " size=" + size);
            return Uri.fromFile(target);
        } catch (Exception error) {
            Log.w(TAG, "could not copy selected file", error);
            if (target.exists()) {
                target.delete();
            }
            return null;
        } finally {
            try {
                if (output != null) {
                    output.close();
                }
                if (input != null) {
                    input.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Deliver exactly once; a cancelled chooser must clear the WebView callback. */
    private void deliver(Uri[] results) {
        ValueCallback<Uri[]> callback = pending;
        pending = null;
        if (callback != null) {
            callback.onReceiveValue(results);
        }
    }

    @Override
    protected void onDestroy() {
        deliver(null);
        super.onDestroy();
    }
}
