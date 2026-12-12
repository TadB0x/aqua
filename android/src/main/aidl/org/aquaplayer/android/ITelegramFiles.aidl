package org.aquaplayer.android;

import android.os.ParcelFileDescriptor;

interface ITelegramFiles {
    int scan() = 0;
    String[] page(int offset) = 1;
    ParcelFileDescriptor openFile(String path) = 2;
    void destroy() = 16777114;
}
