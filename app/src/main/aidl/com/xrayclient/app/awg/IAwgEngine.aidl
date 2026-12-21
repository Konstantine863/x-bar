package com.xrayclient.app.awg;

import android.os.ParcelFileDescriptor;

interface IAwgEngine {
    String start(in ParcelFileDescriptor pfd, long mtu, String uapiConfig);
    String stats();
    void stop();
}
