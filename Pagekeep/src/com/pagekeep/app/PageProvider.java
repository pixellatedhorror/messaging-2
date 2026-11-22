package com.pagekeep.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Lets other apps read a saved page we share with them: content://com.pagekeep.app.files/<id>/<name>.
 * Read-only, and only for URIs we explicitly grant (not exported).
 */
public class PageProvider extends ContentProvider {
    static final String AUTHORITY = "com.pagekeep.app.files";

    static Uri uriFor(JSONObject e) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(e.optString("id")).appendPath(Pages.exportName(e)).build();
    }

    private JSONObject entry(Uri uri) {
        if (uri.getPathSegments().isEmpty()) return null;
        return Library.get(getContext(), uri.getPathSegments().get(0));
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        JSONObject e = entry(uri);
        return e != null && e.optString("kind").equals("html") ? "text/html" : "multipart/related";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        JSONObject e = entry(uri);
        if (e == null) throw new FileNotFoundException();
        Context c = getContext();
        File f = Library.file(c, e);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String sel, String[] args, String sort) {
        JSONObject e = entry(uri);
        if (e == null) return null;
        if (projection == null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(projection, 1);
        Object[] row = new Object[projection.length];
        for (int i = 0; i < projection.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(projection[i])) row[i] = Pages.exportName(e);
            else if (OpenableColumns.SIZE.equals(projection[i])) row[i] = Library.file(getContext(), e).length();
        }
        c.addRow(row);
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
