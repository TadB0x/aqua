package org.aquaplayer.android;

import android.os.ParcelFileDescriptor;

interface ITelegramFiles {
    int scan() = 0;
    String[] page(int offset) = 1;
    ParcelFileDescriptor openFile(String path) = 2;
    long privateSize(String path) = 3;
    byte[] readPrivate(String path, long offset, int count) = 4;
    void destroy() = 16777114;
}
