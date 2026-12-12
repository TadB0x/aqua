package org.aquaplayer.android;

import android.media.MediaDataSource;
import android.os.RemoteException;
import java.io.IOException;
import java.io.InputStream;

/** Random access to an original cache file through bounded, read-only Binder calls. */
final class PrivateCacheSource extends MediaDataSource {
    private final ITelegramFiles service;
    private final String path;
    private final long size;
    private long windowStart = -1;
    private byte[] window = new byte[0];
    private boolean closed;

    PrivateCacheSource(ITelegramFiles service, String path) throws IOException {
        if (service==null) throw new IOException("Shizuku disconnected");
        this.service=service;
        this.path=path;
        try { size=service.privateSize(path); }
        catch (RemoteException error) { throw new IOException(error); }
        if (size<0) throw new IOException("Telegram cache file is unavailable");
    }

    @Override public synchronized int readAt(long position, byte[] buffer, int offset, int count)
            throws IOException {
        if (closed) throw new IOException("Telegram cache source closed");
        if (count==0) return 0;
        if (position>=size) return -1;
        if (position<windowStart || position>=windowStart+window.length) {
            try { window=service.readPrivate(path,position,TelegramFiles.MAX_READ); }
            catch (RemoteException error) { throw new IOException(error); }
            if (window==null) {
                window=new byte[0];
                throw new IOException("Could not read the Telegram cache file");
            }
            windowStart=position;
        }
        if (window.length==0) return -1;
        int start=(int)(position-windowStart);
        int length=Math.min(count,window.length-start);
        System.arraycopy(window,start,buffer,offset,length);
        return length;
    }

    @Override public long getSize() { return size; }

    InputStream stream() {
        return new InputStream() {
            private final byte[] single = new byte[1];
            private long position;
            @Override public int read() throws IOException {
                return read(single,0,1)<0 ? -1 : single[0]&255;
            }
            @Override public int read(byte[] buffer,int offset,int length) throws IOException {
                int n=readAt(position,buffer,offset,length);
                if (n>0) position+=n;
                return n;
            }
            @Override public void close() { PrivateCacheSource.this.close(); }
        };
    }

    @Override public synchronized void close() {
        closed=true;
        window=new byte[0];
    }
}
