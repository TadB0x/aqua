package org.aquaplayer.android;

import android.os.Environment;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.util.*;

/** Read-only Shizuku user service for Telegram downloads. */
public final class TelegramFiles extends ITelegramFiles.Stub {
    private static final String[] PACKAGES = {"org.telegram.messenger.web","org.telegram.messenger"};
    private static final Set<String> TYPES = new HashSet<>(Arrays.asList(
        "mp3","flac","ogg","opus","wav","m4a","aac","amr","mid","midi","lrc"));
    private final List<String> entries = new ArrayList<>();
    private final Set<String> readable = new HashSet<>();
    static final int MAX_READ = 64 * 1024;

    @Override public synchronized int scan() {
        List<String> found = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        File storage = Environment.getExternalStorageDirectory();
        boolean accessible = false;
        for (String name : PACKAGES) {
            accessible |= crawl(storage,"Android/data/"+name+"/files", visited, found, false);
            accessible |= crawl(storage,"Android/data/"+name+"/cache", visited, found, false);
            accessible |= crawl(storage,"Android/media/"+name, visited, found, false);
        }
        accessible |= crawl(storage,"Telegram", visited, found, false);
        accessible |= crawl(storage,"Download/Telegram", visited, found, false);
        if (Process.myUid() == 0) {
            // Android partitions Linux UIDs into 100000-ID ranges per profile.
            int profile = Binder.getCallingUid() / 100000;
            accessible |= crawl(new File("/data/user/"+profile),
                PACKAGES[0]+"/cache", visited, found, true);
        }
        Collections.sort(found);
        entries.clear();
        entries.addAll(found);
        readable.clear();
        readable.addAll(found);
        return accessible ? entries.size() : -1;
    }

    private boolean crawl(File base, String relative, Set<String> visited, List<String> found,
                          boolean privateCache) {
        try {
            File folder = new File(base,relative);
            String root = folder.getCanonicalPath();
            // Skip redirected roots and require descendants to stay under the same root.
            if (!root.equals(new File(base.getCanonicalPath(),relative).getPath()))
                return false;
            File[] initial = folder.listFiles();
            if (initial == null) return false;
            ArrayDeque<File> pending = new ArrayDeque<>(Arrays.asList(initial));
            while (!pending.isEmpty()) {
                File item = pending.removeFirst();
                String path = item.getCanonicalPath();
                if (!path.startsWith(root+File.separator) || !visited.add(path)) continue;
                if (privateCache && !path.equals(new File(item.getParentFile().getCanonicalFile(),item.getName()).getPath()))
                    continue;
                if (item.isDirectory()) {
                    File[] children = item.listFiles();
                    if (children != null) Collections.addAll(pending,children);
                } else if (item.isFile() && item.length()>0 &&
                           (allowed(path) || (privateCache && cachedAudio(item)))) {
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
        if (path == null || privatePath(path) || !readable.contains(path)) return null;
        try {
            File item = new File(path);
            if (!path.equals(item.getCanonicalPath()) || !item.isFile()) return null;
            return ParcelFileDescriptor.open(item,ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException | SecurityException failure) { return null; }
    }

    static boolean privatePath(String path) { return path.startsWith("/data/"); }

    private FileDescriptor openPrivate(String path) throws IOException, ErrnoException {
        if (Process.myUid()!=0 || path==null || !privatePath(path) || !readable.contains(path)
            || !path.equals(new File(path).getCanonicalPath())) throw new FileNotFoundException();
        return Os.open(path, OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW | OsConstants.O_NONBLOCK, 0);
    }

    @Override public synchronized long privateSize(String path) {
        try {
            FileDescriptor fd=openPrivate(path);
            try {
                android.system.StructStat stat=Os.fstat(fd);
                return OsConstants.S_ISREG(stat.st_mode) ? stat.st_size : -1;
            } finally { Os.close(fd); }
        } catch (IOException | ErrnoException | SecurityException error) { return -1; }
    }

    @Override public synchronized byte[] readPrivate(String path, long offset, int count) {
        if (offset<0 || count<0 || count>MAX_READ) return null;
        try {
            FileDescriptor fd=openPrivate(path);
            try {
                if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) return null;
                byte[] data=new byte[count];
                int n=Os.pread(fd,data,0,count,offset);
                return n==count ? data : Arrays.copyOf(data,n);
            } finally { Os.close(fd); }
        } catch (IOException | ErrnoException | SecurityException error) { return null; }
    }

    private boolean cachedAudio(File file) {
        String name=file.getName().toLowerCase(Locale.ROOT);
        if (!name.matches("[0-9]+_[0-9]+(?:\\.file)?")) return false;
        try (InputStream input=new FileInputStream(file)) {
            byte[] header=Lyrics.read(input,128);
            if (header.length<4) return false;
            String signature=new String(header,java.nio.charset.StandardCharsets.ISO_8859_1);
            return signature.startsWith("ID3") || signature.startsWith("fLaC")
                || (signature.startsWith("OggS") && (signature.contains("OpusHead") || signature.contains("vorbis")))
                || (signature.startsWith("RIFF") && signature.startsWith("WAVE",8))
                || signature.startsWith("ftypM4A ",4);
        } catch (IOException error) { return false; }
    }

    private boolean allowed(String path) {
        int dot = path.lastIndexOf('.');
        return dot >= 0 && TYPES.contains(path.substring(dot+1).toLowerCase(Locale.ROOT));
    }

    @Override public void destroy() { System.exit(0); }
}
