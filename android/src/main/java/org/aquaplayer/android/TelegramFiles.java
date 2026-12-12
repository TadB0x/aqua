package org.aquaplayer.android;

import android.os.Environment;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.*;

/** Read-only Shizuku user service for Telegram's shared-storage downloads. */
public final class TelegramFiles extends ITelegramFiles.Stub {
    private static final String[] PACKAGES = {"org.telegram.messenger.web","org.telegram.messenger"};
    private static final Set<String> TYPES = new HashSet<>(Arrays.asList(
        "mp3","flac","ogg","opus","wav","m4a","aac","amr","mid","midi","lrc"));
    private final List<String> entries = new ArrayList<>();
    private final Set<String> readable = new HashSet<>();

    @Override public synchronized int scan() {
        List<String> found = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        File storage = Environment.getExternalStorageDirectory();
        boolean accessible = false;
        for (String name : PACKAGES) {
            accessible |= crawl(new File(storage,"Android/data/"+name+"/files"), storage, visited, found);
            accessible |= crawl(new File(storage,"Android/data/"+name+"/cache"), storage, visited, found);
            accessible |= crawl(new File(storage,"Android/media/"+name), storage, visited, found);
        }
        accessible |= crawl(new File(storage,"Telegram"), storage, visited, found);
        accessible |= crawl(new File(storage,"Download/Telegram"), storage, visited, found);
        Collections.sort(found);
        entries.clear();
        entries.addAll(found);
        readable.addAll(found);
        return accessible ? entries.size() : -1;
    }

    private boolean crawl(File folder, File storage, Set<String> visited, List<String> found) {
        try {
            String root = folder.getCanonicalPath();
            // Skip redirected roots and require descendants to stay under the same root.
            if (!root.equals(storage.getCanonicalPath()+folder.getAbsolutePath().substring(storage.getAbsolutePath().length())))
                return false;
            File[] initial = folder.listFiles();
            if (initial == null) return false;
            ArrayDeque<File> pending = new ArrayDeque<>(Arrays.asList(initial));
            while (!pending.isEmpty()) {
                File item = pending.removeFirst();
                String path = item.getCanonicalPath();
                if (!path.startsWith(root+File.separator) || !visited.add(path)) continue;
                if (item.isDirectory()) {
                    File[] children = item.listFiles();
                    if (children != null) Collections.addAll(pending,children);
                } else if (item.isFile() && item.length()>0 && allowed(path)) {
                    found.add(path);
                }
            }
            return true;
        } catch (IOException | SecurityException failure) { return false; }
    }

    @Override public synchronized String[] page(int offset) {
        if (offset < 0 || offset >= entries.size()) return new String[0];
        return entries.subList(offset, Math.min(offset+64,entries.size())).toArray(new String[0]);
    }

    @Override public synchronized ParcelFileDescriptor openFile(String path) {
        if (path == null || !readable.contains(path)) return null;
        try {
            File item = new File(path);
            if (!path.equals(item.getCanonicalPath()) || !item.isFile()) return null;
            return ParcelFileDescriptor.open(item,ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException | SecurityException failure) { return null; }
    }

    private boolean allowed(String path) {
        int dot = path.lastIndexOf('.');
        return dot >= 0 && TYPES.contains(path.substring(dot+1).toLowerCase(Locale.ROOT));
    }

    @Override public void destroy() { System.exit(0); }
}
