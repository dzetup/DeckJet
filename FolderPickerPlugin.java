package com.deckjet.player;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Pemilih folder native (Storage Access Framework) untuk DECKJET.
 * pick()  : buka pemilih folder, kembalikan daftar file audio (rekursif).
 * copy()  : salin satu file audio ke cache aplikasi, kembalikan path-nya.
 * clean() : hapus cache salinan.
 */
@CapacitorPlugin(name = "FolderPicker")
public class FolderPickerPlugin extends Plugin {

    private static final String[] AUDIO_EXT = {
        ".mp3", ".wav", ".ogg", ".oga", ".m4a", ".mp4", ".flac", ".aac",
        ".opus", ".wma", ".amr", ".weba", ".webm", ".3gp"
    };

    @PluginMethod
    public void pick(PluginCall call) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(call, intent, "onPicked");
    }

    @ActivityCallback
    private void onPicked(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result == null
                || result.getResultCode() != Activity.RESULT_OK
                || result.getData() == null
                || result.getData().getData() == null) {
            call.reject("cancel");
            return;
        }
        final Uri tree = result.getData().getData();
        new Thread(() -> {
            try {
                String rootId = DocumentsContract.getTreeDocumentId(tree);
                String folderName = queryName(DocumentsContract.buildDocumentUriUsingTree(tree, rootId));
                if (folderName == null || folderName.isEmpty()) {
                    int cut = Math.max(rootId.lastIndexOf(':'), rootId.lastIndexOf('/'));
                    folderName = cut >= 0 ? rootId.substring(cut + 1) : rootId;
                }
                if (folderName.isEmpty()) folderName = "Musik";

                JSArray files = new JSArray();
                walk(tree, rootId, files, 0);

                JSObject res = new JSObject();
                res.put("folder", folderName);
                res.put("files", files);
                call.resolve(res);
            } catch (Exception e) {
                call.reject(String.valueOf(e.getMessage()));
            }
        }).start();
    }

    @PluginMethod
    public void copy(PluginCall call) {
        final String uriStr = call.getString("uri");
        final String name = call.getString("name", "audio");
        if (uriStr == null) {
            call.reject("uri kosong");
            return;
        }
        new Thread(() -> {
            try {
                File dir = new File(getContext().getCacheDir(), "imp");
                dir.mkdirs();
                String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
                File out = new File(dir, System.nanoTime() + "_" + safe);
                try (InputStream in = getContext().getContentResolver().openInputStream(Uri.parse(uriStr));
                     OutputStream os = new FileOutputStream(out)) {
                    if (in == null) {
                        call.reject("tidak bisa membuka file");
                        return;
                    }
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                JSObject res = new JSObject();
                res.put("path", out.getAbsolutePath());
                call.resolve(res);
            } catch (Exception e) {
                call.reject(String.valueOf(e.getMessage()));
            }
        }).start();
    }

    @PluginMethod
    public void clean(PluginCall call) {
        File dir = new File(getContext().getCacheDir(), "imp");
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        call.resolve();
    }

    private String queryName(Uri docUri) {
        try (Cursor c = getContext().getContentResolver().query(
                docUri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        return null;
    }

    private void walk(Uri tree, String parentId, JSArray out, int depth) {
        if (depth > 8) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId);
        ContentResolver cr = getContext().getContentResolver();
        String[] cols = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        };
        try (Cursor c = cr.query(children, cols, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0L : c.getLong(3);
                if (id == null || name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(tree, id, out, depth + 1);
                } else if (isAudio(name, mime)) {
                    JSObject o = new JSObject();
                    o.put("name", name);
                    o.put("mime", mime == null ? "" : mime);
                    o.put("size", size);
                    o.put("uri", DocumentsContract.buildDocumentUriUsingTree(tree, id).toString());
                    out.put(o);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private boolean isAudio(String name, String mime) {
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("audio/")) return true;
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : AUDIO_EXT) if (n.endsWith(e)) return true;
        return false;
    }
}
